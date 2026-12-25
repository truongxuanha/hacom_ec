package vn.oks.catalog.application.command;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.jspecify.annotations.Nullable;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Component;
import vn.oks.catalog.CatalogBatch.BrandRecord;
import vn.oks.catalog.CatalogBatch.CategoryRecord;
import vn.oks.catalog.application.port.out.TaxonomyRepository;
import vn.oks.catalog.domain.Brand;
import vn.oks.catalog.domain.BrandId;
import vn.oks.catalog.domain.CatalogErrorCode;
import vn.oks.catalog.domain.Category;
import vn.oks.catalog.domain.CategoryId;
import vn.oks.platform.persistence.Savepoint;
import vn.oks.routing.EntityRef;
import vn.oks.routing.EntityType;
import vn.oks.routing.SlugRegistry;
import vn.oks.shared.error.DomainException;

/** The brands and categories of a batch. The caller holds the lock for changes to them, so what is read here stays true. */
@Component
class ImportTaxonomy {

    private final TaxonomyRepository taxonomy;
    private final SlugRegistry slugs;
    private final Savepoint savepoint;

    ImportTaxonomy(TaxonomyRepository taxonomy, SlugRegistry slugs, Savepoint savepoint) {
        this.taxonomy = taxonomy;
        this.slugs = slugs;
        this.savepoint = savepoint;
    }

    /**
     * What pages have to follow.
     *
     * @param brands those that were there before and are different now
     */
    record Changed(Set<BrandId> brands, ChangedCategories categories) {}

    /**
     * @param any whether one is new, or different in anything
     * @param ofProducts those that were there before, and are different now in what the pages of products show or in where
     *     they are
     * @param slugs the addresses that answer differently now: of the new ones, and of those with another slug the former ones
     *     as well
     */
    record ChangedCategories(boolean any, Set<CategoryId> ofProducts, Set<String> slugs) {}

    Changed apply(List<BrandRecord> brands, List<CategoryRecord> categories, ImportReport report) {
        return new Changed(storeBrands(brands, report), storeCategories(categories, report));
    }

    private Set<BrandId> storeBrands(List<BrandRecord> brands, ImportReport report) {
        Map<String, BrandRecord> records =
                RecordChecks.bySourceId(brands, BrandRecord::sourceId, CatalogErrorCode.INVALID_BRAND, report);
        Map<String, Brand> stored = taxonomy.findBrandsBySourceIds(records.keySet()).stream()
                .collect(Collectors.toMap(brand -> Objects.requireNonNull(brand.sourceId()), Function.identity()));
        Set<BrandId> changed = new HashSet<>();
        records.forEach((sourceId, record) -> isolated(sourceId, report, () -> {
            String name = RecordChecks.required(record.name(), "The name", CatalogErrorCode.INVALID_BRAND);
            Brand brand = stored.get(sourceId);
            if (brand == null) {
                savepoint.run(() -> taxonomy.insert(Brand.create(BrandId.newId(), sourceId, name)));
                report.created();
            } else if (brand.rename(name)) {
                savepoint.run(() -> taxonomy.update(brand));
                changed.add(brand.id());
                report.updated();
            } else {
                report.unchanged();
            }
        }));
        return changed;
    }

    private ChangedCategories storeCategories(List<CategoryRecord> categories, ImportReport report) {
        Map<String, CategoryRecord> records = RecordChecks.bySourceId(
                categories, CategoryRecord::sourceId, CatalogErrorCode.INVALID_CATEGORY, report);
        Set<String> mentioned = Stream.concat(
                        records.keySet().stream(), records.values().stream().map(CategoryRecord::parentSourceId))
                .filter(RecordChecks::isId)
                .collect(Collectors.toSet());
        Map<String, Category> known = new HashMap<>();
        taxonomy.findCategoriesBySourceIds(mentioned)
                .forEach(category -> known.put(Objects.requireNonNull(category.sourceId()), category));

        Set<CategoryId> stored = new HashSet<>();
        Set<CategoryId> ofProducts = new HashSet<>();
        Set<String> changedSlugs = new HashSet<>();
        for (Map.Entry<String, CategoryRecord> next : parentsFirst(records, report)) {
            String sourceId = next.getKey();
            isolated(sourceId, report, () -> {
                Category.Content content = contentOf(next.getValue(), known);
                Category category = known.get(sourceId);
                if (category == null) {
                    Category added = Category.create(CategoryId.newId(), sourceId, content);
                    savepoint.run(() -> {
                        assignSlug(added);
                        taxonomy.insert(added);
                    });
                    known.put(sourceId, added);
                    stored.add(added.id());
                    changedSlugs.add(added.content().slug());
                    report.created();
                    return;
                }
                Category.Content before = category.content();
                if (category.edit(content)) {
                    savepoint.run(() -> {
                        assignSlug(category);
                        taxonomy.update(category);
                    });
                    if (!sameForProducts(before, category.content())) {
                        ofProducts.add(category.id());
                    }
                    if (!before.slug().equals(category.content().slug())) {
                        changedSlugs.addAll(slugs.slugsOf(page(category)));
                    }
                    stored.add(category.id());
                    report.updated();
                } else {
                    report.unchanged();
                }
            });
        }
        return new ChangedCategories(!stored.isEmpty(), ofProducts, changedSlugs);
    }

    /**
     * Whether the products in the category keep their pages and their lists. To rebuild them all to find out would hold up
     * every other change to the catalogue.
     */
    private static boolean sameForProducts(Category.Content before, Category.Content after) {
        return before.name().equals(after.name())
                && before.slug().equals(after.slug())
                && Objects.equals(before.parentId(), after.parentId());
    }

    private static EntityRef page(Category category) {
        return new EntityRef(EntityType.CATEGORY, category.id().value());
    }

    /** A category is public as soon as it is there. */
    private void assignSlug(Category category) {
        slugs.assign(page(category), category.content().slug(), true);
    }

    private static Category.Content contentOf(CategoryRecord record, Map<String, Category> known) {
        return new Category.Content(
                RecordChecks.required(record.name(), "The name", CatalogErrorCode.INVALID_CATEGORY),
                RecordChecks.required(record.slug(), "The slug", CatalogErrorCode.INVALID_CATEGORY),
                parentOf(record, known),
                record.position(),
                record.seoTitle(),
                record.seoDescription());
    }

    private static @Nullable CategoryId parentOf(CategoryRecord record, Map<String, Category> known) {
        String parent = record.parentSourceId();
        if (parent == null) {
            return null;
        }
        Category category = known.get(parent);
        if (category == null) {
            throw new DomainException(
                    CatalogErrorCode.UNKNOWN_CATEGORY,
                    "There is no parent category " + parent + ", or it was rejected.");
        }
        return category.id();
    }

    /** The file has them in any order. Those that are inside each other come after no parent at all, and are rejected. */
    private static List<Map.Entry<String, CategoryRecord>> parentsFirst(
            Map<String, CategoryRecord> records, ImportReport report) {
        Map<String, CategoryRecord> waiting = new LinkedHashMap<>(records);
        List<Map.Entry<String, CategoryRecord>> ordered = new ArrayList<>();
        boolean found = true;
        while (found) {
            List<Map.Entry<String, CategoryRecord>> ready = waiting.entrySet().stream()
                    .filter(entry -> !waiting.containsKey(entry.getValue().parentSourceId()))
                    .map(Map.Entry::copyOf)
                    .toList();
            ordered.addAll(ready);
            ready.forEach(entry -> waiting.remove(entry.getKey()));
            found = !ready.isEmpty();
        }
        waiting.keySet()
                .forEach(sourceId -> report.reject(
                        sourceId,
                        new DomainException(
                                CatalogErrorCode.INVALID_CATEGORY,
                                "The category is inside itself, or inside one that is.")));
        return ordered;
    }

    private static void isolated(String sourceId, ImportReport report, Runnable work) {
        try {
            work.run();
        } catch (DomainException e) {
            report.reject(sourceId, e);
        } catch (DataIntegrityViolationException e) {
            report.reject(sourceId, e);
        }
    }
}
