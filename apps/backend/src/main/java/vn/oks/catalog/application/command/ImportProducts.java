package vn.oks.catalog.application.command;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.jspecify.annotations.Nullable;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Component;
import vn.oks.catalog.CatalogBatch.DocumentRecord;
import vn.oks.catalog.CatalogBatch.PictureRecord;
import vn.oks.catalog.CatalogBatch.PriceRecord;
import vn.oks.catalog.CatalogBatch.ProductRecord;
import vn.oks.catalog.CatalogBatch.SpecificationRecord;
import vn.oks.catalog.CatalogBatch.VariantRecord;
import vn.oks.catalog.application.port.out.HtmlSanitizer;
import vn.oks.catalog.application.port.out.HtmlSanitizer.Imported;
import vn.oks.catalog.application.port.out.ProductRepository;
import vn.oks.catalog.application.port.out.TaxonomyRepository;
import vn.oks.catalog.domain.Brand;
import vn.oks.catalog.domain.BrandId;
import vn.oks.catalog.domain.CatalogErrorCode;
import vn.oks.catalog.domain.Category;
import vn.oks.catalog.domain.CategoryId;
import vn.oks.catalog.domain.Document;
import vn.oks.catalog.domain.HttpsUrl;
import vn.oks.catalog.domain.MediaItem;
import vn.oks.catalog.domain.Product;
import vn.oks.catalog.domain.ProductContent;
import vn.oks.catalog.domain.ProductId;
import vn.oks.catalog.domain.ProductStatus;
import vn.oks.catalog.domain.Specification;
import vn.oks.catalog.domain.Variant;
import vn.oks.catalog.domain.VariantId;
import vn.oks.platform.persistence.Savepoint;
import vn.oks.routing.SlugRegistry.SlugChange;
import vn.oks.shared.error.DomainException;
import vn.oks.shared.money.Money;

/** The products of a batch. The caller holds the lock against changes to brands and categories. */
@Component
class ImportProducts {

    /**
     * Where Sapo keeps the pictures of the shop. It answers over https as well, but older descriptions still say http, which
     * a browser does not load into our pages.
     */
    private static final Pattern SAPO_PICTURE = Pattern.compile("(?is)\\s*http://(bizweb\\.dktcdn\\.net/.*)");

    private final ProductRepository products;
    private final TaxonomyRepository taxonomy;
    private final HtmlSanitizer sanitizer;
    private final ProductStorage storage;
    private final Savepoint savepoint;

    ImportProducts(
            ProductRepository products,
            TaxonomyRepository taxonomy,
            HtmlSanitizer sanitizer,
            ProductStorage storage,
            Savepoint savepoint) {
        this.products = products;
        this.taxonomy = taxonomy;
        this.sanitizer = sanitizer;
        this.storage = storage;
        this.savepoint = savepoint;
    }

    /** @param before the content that is stored, or null for a new product */
    private record Write(
            String sourceId, Product product, @Nullable ProductContent before, List<String> droppedPictures) {}

    private record Wanted(ProductContent content, List<String> droppedPictures) {}

    /** The brands and categories the products of the batch refer to, by source id. */
    private record References(Map<String, BrandId> brands, Map<String, CategoryId> categories) {}

    /** @return the products that were written, with what became of their slugs; their pages are still to be rebuilt */
    Map<ProductId, SlugChange> apply(List<ProductRecord> batch, ImportReport report) {
        Map<String, ProductRecord> records =
                RecordChecks.bySourceId(batch, ProductRecord::sourceId, CatalogErrorCode.INVALID_PRODUCT, report);
        Map<String, Product> stored = products.findBySourceIds(records.keySet()).stream()
                .collect(Collectors.toMap(product -> Objects.requireNonNull(product.sourceId()), Function.identity()));
        References references = referencesOf(records.values());

        Map<String, Wanted> added = new LinkedHashMap<>();
        List<Write> writes = new ArrayList<>();
        records.forEach((sourceId, record) -> {
            try {
                Product product = stored.get(sourceId);
                ProductContent before = product == null ? null : product.content();
                Wanted wanted = wantedOf(record, before, references);
                if (product == null) {
                    added.put(sourceId, wanted);
                } else if (product.edit(wanted.content())) {
                    writes.add(new Write(sourceId, product, before, wanted.droppedPictures()));
                } else {
                    report.unchanged();
                    warnOfDropped(wanted.droppedPictures(), sourceId, wanted.content(), report);
                }
            } catch (DomainException e) {
                report.reject(sourceId, e);
            }
        });
        // By slug, so that two imports of the same new products give out the slugs in the same order.
        added.entrySet().stream()
                .sorted(Comparator.comparing(entry -> entry.getValue().content().slug()))
                .forEach(entry -> writes.add(new Write(
                        entry.getKey(),
                        Product.create(
                                ProductId.newId(),
                                entry.getKey(),
                                entry.getValue().content()),
                        null,
                        entry.getValue().droppedPictures())));
        writes.sort(Comparator.comparing(write -> write.product().id().value()));
        return store(writes, report);
    }

    /**
     * All slugs before the first product, as every write to the catalogue does it. When a product turns out to be refused, its
     * slug cannot be taken back alone: everything is taken back and stored again without it.
     */
    private Map<ProductId, SlugChange> store(List<Write> writes, ImportReport report) {
        List<Write> left = new ArrayList<>(writes);
        while (true) {
            Map<ProductId, SlugChange> assigned = new LinkedHashMap<>();
            Write[] current = new Write[1];
            try {
                savepoint.run(() -> {
                    for (Write write : left) {
                        current[0] = write;
                        assigned.put(write.product().id(), storage.assignSlug(write.product()));
                    }
                    for (Write write : left) {
                        current[0] = write;
                        storage.store(write.product(), write.before());
                    }
                });
                for (Write write : left) {
                    if (write.before() == null) {
                        report.created();
                    } else {
                        report.updated();
                    }
                    warnOfDropped(
                            write.droppedPictures(),
                            write.sourceId(),
                            write.product().content(),
                            report);
                }
                return assigned;
            } catch (DomainException e) {
                report.reject(current[0].sourceId(), e);
            } catch (DataIntegrityViolationException e) {
                report.reject(current[0].sourceId(), e);
            }
            left.remove(current[0]);
        }
    }

    private References referencesOf(Collection<ProductRecord> records) {
        Set<String> brands = records.stream()
                .map(ProductRecord::brandSourceId)
                .filter(RecordChecks::isId)
                .collect(Collectors.toSet());
        Set<String> categories = records.stream()
                .flatMap(record -> Stream.concat(
                        record.categorySourceIds().stream(),
                        Stream.of(record).map(ProductRecord::primaryCategorySourceId)))
                .filter(RecordChecks::isId)
                .collect(Collectors.toSet());
        return new References(
                taxonomy.findBrandsBySourceIds(brands).stream()
                        .collect(Collectors.toMap(brand -> Objects.requireNonNull(brand.sourceId()), Brand::id)),
                taxonomy.findCategoriesBySourceIds(categories).stream()
                        .collect(Collectors.toMap(
                                category -> Objects.requireNonNull(category.sourceId()), Category::id)));
    }

    private Wanted wantedOf(ProductRecord record, @Nullable ProductContent before, References references) {
        Imported description = sanitizer.sanitizeImported(record.descriptionHtml(), ImportProducts::overHttps);
        ProductContent content = new ProductContent(
                required(record.name(), "The name"),
                required(record.slug(), "The slug"),
                statusOf(record.status()),
                brandOf(record.brandSourceId(), references),
                record.primaryCategorySourceId() == null
                        ? null
                        : categoryOf(record.primaryCategorySourceId(), references),
                record.categorySourceIds().stream()
                        .map(category -> categoryOf(category, references))
                        .collect(Collectors.toSet()),
                record.summary(),
                description.html(),
                record.specifications().stream()
                        .map(ImportProducts::specificationOf)
                        .toList(),
                variantsOf(record.variants(), before == null ? List.of() : before.variants()),
                record.media().stream().map(ImportProducts::pictureOf).toList(),
                record.documents().stream().map(ImportProducts::documentOf).toList(),
                record.seoTitle(),
                record.seoDescription());
        return new Wanted(content, description.droppedPictures());
    }

    /** Only of products that were taken: whatever a rejected one says is not on any page. */
    private static void warnOfDropped(
            List<String> pictures, String sourceId, ProductContent content, ImportReport report) {
        if (!pictures.isEmpty()) {
            report.warn(
                    sourceId,
                    "The description of \"" + content.name() + "\" loses " + pictures.size()
                            + " picture(s) that cannot be shown: " + String.join(", ", pictures));
        }
    }

    /**
     * A variant that is still there keeps its id, because baskets and quotations refer to it: found by its source id, or, when
     * one side has none, by being the only variant before and after.
     */
    private static List<Variant> variantsOf(List<VariantRecord> records, List<Variant> before) {
        if (records.stream().map(VariantRecord::sourceId).anyMatch(id -> id != null && !RecordChecks.isId(id))) {
            throw RecordChecks.notAnId(CatalogErrorCode.INVALID_PRODUCT);
        }
        if (records.size() == 1 && before.size() == 1) {
            VariantRecord record = records.getFirst();
            Variant only = before.getFirst();
            if (record.sourceId() == null || only.sourceId() == null) {
                return List.of(
                        variantOf(record, only.id(), record.sourceId() == null ? only.sourceId() : record.sourceId()));
            }
        }
        Set<String> seen = new HashSet<>();
        for (VariantRecord record : records) {
            if (records.size() > 1
                    && !seen.add(required(record.sourceId(), "The source id of one of several variants"))) {
                throw invalid("Two variants have the source id " + record.sourceId() + ".");
            }
        }
        Map<String, VariantId> known = before.stream()
                .filter(variant -> variant.sourceId() != null)
                .collect(Collectors.toMap(variant -> Objects.requireNonNull(variant.sourceId()), Variant::id));
        return records.stream()
                .map(record -> {
                    VariantId id = record.sourceId() == null ? null : known.get(record.sourceId());
                    return variantOf(record, id == null ? VariantId.newId() : id, record.sourceId());
                })
                .toList();
    }

    private static Variant variantOf(VariantRecord record, VariantId id, @Nullable String sourceId) {
        return new Variant(id, record.name(), record.sku(), priceOf(record.price()), record.priceVisible(), sourceId);
    }

    /** Zero is how Sapo says "on request". */
    private static @Nullable Money priceOf(@Nullable PriceRecord price) {
        if (price == null) {
            return null;
        }
        String amount = required(price.amount(), "The amount of a price");
        String currency = required(price.currency(), "The currency of a price");
        try {
            BigDecimal value = new BigDecimal(amount);
            return value.signum() == 0 ? null : new Money(value, currency);
        } catch (IllegalArgumentException e) {
            throw invalid("\"" + amount + " " + currency + "\" is no price.");
        }
    }

    private static ProductStatus statusOf(@Nullable String status) {
        return Stream.of(ProductStatus.values())
                .filter(known -> known.name().equals(status))
                .findFirst()
                .orElseThrow(() -> invalid("The status is DRAFT or PUBLISHED, not " + status + "."));
    }

    private static @Nullable BrandId brandOf(@Nullable String sourceId, References references) {
        if (sourceId == null) {
            return null;
        }
        BrandId brand = references.brands().get(sourceId);
        if (brand == null) {
            throw new DomainException(CatalogErrorCode.UNKNOWN_BRAND, "There is no brand " + sourceId + ".");
        }
        return brand;
    }

    private static CategoryId categoryOf(String sourceId, References references) {
        CategoryId category = references.categories().get(sourceId);
        if (category == null) {
            throw new DomainException(CatalogErrorCode.UNKNOWN_CATEGORY, "There is no category " + sourceId + ".");
        }
        return category;
    }

    private static Specification specificationOf(SpecificationRecord record) {
        return new Specification(
                required(record.label(), "The label of a specification"),
                required(record.value(), "The value of a specification"));
    }

    private static MediaItem pictureOf(PictureRecord record) {
        return new MediaItem(
                new HttpsUrl(overHttps(required(record.url(), "The address of a picture"))),
                record.alt(),
                record.width(),
                record.height());
    }

    private static Document documentOf(DocumentRecord record) {
        return new Document(
                required(record.name(), "The name of a document"),
                new HttpsUrl(required(record.url(), "The address of a document")));
    }

    private static String overHttps(String address) {
        Matcher sapo = SAPO_PICTURE.matcher(address);
        return sapo.matches() ? "https://" + sapo.group(1) : address;
    }

    private static String required(@Nullable String value, String field) {
        return RecordChecks.required(value, field, CatalogErrorCode.INVALID_PRODUCT);
    }

    private static DomainException invalid(String detail) {
        return new DomainException(CatalogErrorCode.INVALID_PRODUCT, detail);
    }
}
