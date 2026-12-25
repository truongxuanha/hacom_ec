package vn.oks.catalog.adapter.out.persistence;

import static vn.oks.jooq.catalog.Sequences.PRODUCT_PAGE_REVISION;
import static vn.oks.jooq.catalog.Tables.BRANDS;
import static vn.oks.jooq.catalog.Tables.PRODUCTS;
import static vn.oks.jooq.catalog.Tables.PRODUCT_CATEGORIES;
import static vn.oks.jooq.catalog.Tables.PRODUCT_MEDIA;
import static vn.oks.jooq.catalog.Tables.PRODUCT_PAGE_VIEW;
import static vn.oks.jooq.catalog.Tables.PRODUCT_PICTURES;

import java.time.Clock;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import org.jooq.Condition;
import org.jooq.DSLContext;
import org.jooq.Field;
import org.jooq.JSONB;
import org.jooq.impl.DSL;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import vn.oks.catalog.application.ProductCardView;
import vn.oks.catalog.application.ProductPageView;
import vn.oks.catalog.application.port.out.DescriptionPictures;
import vn.oks.catalog.application.port.out.ProductPageProjector;
import vn.oks.catalog.domain.Brand;
import vn.oks.catalog.domain.BrandId;
import vn.oks.catalog.domain.CategoryId;
import vn.oks.catalog.domain.Product;
import vn.oks.catalog.domain.ProductId;
import vn.oks.catalog.domain.ProductStatus;
import vn.oks.catalog.events.ProductsChanged.Change;
import vn.oks.jooq.catalog.tables.records.CategoryProductsRecord;
import vn.oks.jooq.catalog.tables.records.ProductPageViewRecord;
import vn.oks.jooq.catalog.tables.records.ProductPicturesRecord;
import vn.oks.media.Picture;
import vn.oks.media.PictureLibrary;
import vn.oks.platform.persistence.Utc;

/**
 * Every method takes the lock on brands and categories before it reads anything. Whoever reads a table keeps others from
 * changing its structure: a migration that has the lock already would wait for the reader, and the reader for the lock.
 */
@Repository
class JooqProductPageProjector implements ProductPageProjector {

    /** How many products are in memory at a time; a description alone can have 200,000 characters. */
    private static final int CHUNK = 100;

    private static final Field<List<String>> GALLERY = DSL.multiset(
                    DSL.select(PRODUCT_MEDIA.URL).from(PRODUCT_MEDIA).where(PRODUCT_MEDIA.PRODUCT_ID.eq(PRODUCTS.ID)))
            .convertFrom(rows -> rows.map(row -> row.value1()));

    private final DSLContext dsl;
    private final Clock clock;
    private final JsonMapper json;
    private final PictureLibrary pictures;
    private final DescriptionPictures descriptions;

    JooqProductPageProjector(
            DSLContext dsl, Clock clock, JsonMapper json, PictureLibrary pictures, DescriptionPictures descriptions) {
        this.dsl = dsl;
        this.clock = clock;
        this.json = json;
        this.pictures = pictures;
        this.descriptions = descriptions;
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public List<Change> rebuild(Collection<ProductId> products) {
        TaxonomyLock.forProductChange(dsl);
        return rebuildInChunks(products.stream().map(ProductId::value).collect(Collectors.toSet()));
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public List<Change> rebuildOfBrands(Collection<BrandId> brands) {
        TaxonomyLock.forProductChange(dsl);
        return rebuildPublished(
                PRODUCTS.BRAND_ID.in(brands.stream().map(BrandId::value).toList()));
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public List<Change> rebuildOfCategories(Collection<CategoryId> categories) {
        TaxonomyLock.forProductChange(dsl);
        List<UUID> changed = categories.stream().map(CategoryId::value).toList();
        return rebuildPublished(PRODUCTS.ID.in(DSL.select(PRODUCT_CATEGORIES.PRODUCT_ID)
                .from(PRODUCT_CATEGORIES)
                .where(PRODUCT_CATEGORIES.CATEGORY_ID.in(CategoryTree.below(dsl, changed)))));
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public List<Change> rebuildUsing(Collection<String> pictureUrls) {
        TaxonomyLock.forProductChange(dsl);
        return rebuildInChunks(dsl.selectDistinct(PRODUCT_PICTURES.PRODUCT_ID)
                .from(PRODUCT_PICTURES)
                .where(PRODUCT_PICTURES.URL.eq(DSL.any(pictureUrls.toArray(String[]::new))))
                .fetchSet(PRODUCT_PICTURES.PRODUCT_ID));
    }

    private List<Change> rebuildPublished(Condition condition) {
        return rebuildInChunks(dsl.select(PRODUCTS.ID)
                .from(PRODUCTS)
                .where(condition)
                .and(PRODUCTS.STATUS.eq(ProductStatus.PUBLISHED.name()))
                .fetchSet(PRODUCTS.ID));
    }

    private List<Change> rebuildInChunks(Set<UUID> ids) {
        if (ids.isEmpty()) {
            return List.of();
        }
        List<UUID> ordered = ids.stream().sorted().toList();
        lock(ordered);
        Map<String, Picture> ready = pictures.pictures(recordPictures(ordered));
        List<Change> changes = new ArrayList<>();
        chunksOf(ordered).forEach(chunk -> changes.addAll(rebuildChunk(chunk, ready)));
        return changes;
    }

    private static Stream<List<UUID>> chunksOf(List<UUID> ids) {
        return IntStream.iterate(0, start -> start < ids.size(), start -> start + CHUNK)
                .mapToObj(start -> ids.subList(start, Math.min(start + CHUNK, ids.size())));
    }

    /**
     * Those of all products that are rebuilt, published or not, for one question to the media module: it adds the new addresses
     * in order, so two rebuilds that have some in common wait for each other. Asked once for each chunk, each could wait for an
     * address of the other.
     */
    private Set<String> recordPictures(List<UUID> ids) {
        Set<String> urls = new HashSet<>();
        chunksOf(ids).forEach(chunk -> {
            Set<ProductPicturesRecord> wanted = picturesOf(chunk);
            replacePictures(chunk, wanted);
            wanted.forEach(picture -> urls.add(picture.getUrl()));
        });
        return urls;
    }

    /** Without the addresses that are too long: they never have a picture, and the index on them would refuse the product. */
    private Set<ProductPicturesRecord> picturesOf(List<UUID> ids) {
        Set<ProductPicturesRecord> wanted = new HashSet<>();
        dsl.select(PRODUCTS.ID, PRODUCTS.DESCRIPTION_HTML, GALLERY)
                .from(PRODUCTS)
                .where(PRODUCTS.ID.in(ids))
                .forEach(row -> Stream.concat(row.value3().stream(), descriptions.addressesIn(row.value2()).stream())
                        .filter(PictureLibrary::canRecord)
                        .forEach(url -> wanted.add(new ProductPicturesRecord(row.value1(), url))));
        return wanted;
    }

    /** Writes only what is different: most rebuilds are not about the pictures. */
    private void replacePictures(List<UUID> ids, Set<ProductPicturesRecord> wanted) {
        Set<ProductPicturesRecord> stored = new HashSet<>(dsl.selectFrom(PRODUCT_PICTURES)
                .where(PRODUCT_PICTURES.PRODUCT_ID.in(ids))
                .fetch());
        List<ProductPicturesRecord> gone =
                stored.stream().filter(row -> !wanted.contains(row)).toList();
        List<ProductPicturesRecord> added =
                wanted.stream().filter(row -> !stored.contains(row)).toList();
        if (!gone.isEmpty()) {
            dsl.deleteFrom(PRODUCT_PICTURES)
                    .where(DSL.row(PRODUCT_PICTURES.PRODUCT_ID, PRODUCT_PICTURES.URL)
                            .in(gone.stream()
                                    .map(row -> DSL.row(row.getProductId(), row.getUrl()))
                                    .toList()))
                    .execute();
        }
        if (!added.isEmpty()) {
            dsl.insertInto(PRODUCT_PICTURES).set(added).execute();
        }
    }

    private List<Change> rebuildChunk(List<UUID> ids, Map<String, Picture> ready) {
        List<Product> products = ProductRows.fetch(dsl, json, PRODUCTS.ID.in(ids));
        Map<UUID, ProductPageViewRecord> stored = dsl.selectFrom(PRODUCT_PAGE_VIEW)
                .where(PRODUCT_PAGE_VIEW.PRODUCT_ID.in(ids))
                .fetchMap(PRODUCT_PAGE_VIEW.PRODUCT_ID);
        Map<UUID, Map<UUID, String>> storedLists = CategoryProductRows.fetch(dsl, ids);
        Map<UUID, Brand> brands = brandsOf(products);
        CategoryTree categories = categoriesOf(products, stored.values(), storedLists);

        List<ProductPageViewRecord> toStore = new ArrayList<>();
        List<UUID> toDelete = new ArrayList<>();
        List<CategoryProductsRecord> toList = new ArrayList<>();
        List<CategoryProductsRecord> toUnlist = new ArrayList<>();
        List<Change> changes = new ArrayList<>();
        for (Product product : products) {
            UUID id = product.id().value();
            Shown before = new Shown(stored.get(id), storedLists.getOrDefault(id, Map.of()));
            Shown wanted = product.published()
                    ? new Shown(pageRow(product, brands, categories, ready), listsOf(product, categories))
                    : Shown.NOWHERE;
            boolean samePage = samePage(before.page(), wanted.page());
            if (samePage && before.lists().equals(wanted.lists())) {
                continue;
            }
            if (wanted.page() == null) {
                // Takes the product off the lists as well: see the foreign key of category_products.
                toDelete.add(id);
            } else {
                if (!samePage) {
                    toStore.add(wanted.page());
                }
                for (UUID category : differing(before.lists(), wanted.lists())) {
                    String name = wanted.lists().get(category);
                    if (name == null) {
                        toUnlist.add(new CategoryProductsRecord(
                                category, id, before.lists().get(category)));
                    } else {
                        toList.add(new CategoryProductsRecord(category, id, name));
                    }
                }
            }
            changes.add(change(product, before, wanted, samePage, categories));
        }
        store(toStore);
        delete(toDelete);
        CategoryProductRows.store(dsl, toList);
        CategoryProductRows.delete(dsl, toUnlist);
        return changes;
    }

    /**
     * Where the public sees a product.
     *
     * @param page null when it has none
     * @param lists the categories that list it, each with the name it has there
     */
    private record Shown(@Nullable ProductPageViewRecord page, Map<UUID, String> lists) {
        static final Shown NOWHERE = new Shown(null, Map.of());
    }

    /**
     * On its own, before anything is read: a statement that had to wait for a row lock still sees the other tables as they
     * were when it started.
     * <p>
     * All of them in the same order in every rebuild, so that two wait for each other instead of ending in a deadlock, and
     * before the first picture: whoever holds a picture does not wait for a product. The order of the writes before the
     * rebuild is up to the caller: see ProductRepository. One transaction can rebuild more than once only if it holds the lock
     * for changes to brands and categories, which keeps every other rebuild away.
     */
    private void lock(List<UUID> ids) {
        dsl.select(PRODUCTS.ID)
                .from(PRODUCTS)
                .where(PRODUCTS.ID.in(ids))
                .orderBy(PRODUCTS.ID)
                .forNoKeyUpdate()
                .execute();
    }

    private Map<UUID, Brand> brandsOf(List<Product> products) {
        Set<UUID> ids = products.stream()
                .map(product -> product.content().brandId())
                .filter(Objects::nonNull)
                .map(BrandId::value)
                .collect(Collectors.toSet());
        return dsl.selectFrom(BRANDS).where(BRANDS.ID.in(ids)).fetchMap(BRANDS.ID, JooqTaxonomyRepository::toDomain);
    }

    /** Those the products are in now, and those that the stored pages and lists have them in. */
    private CategoryTree categoriesOf(
            List<Product> products,
            Collection<ProductPageViewRecord> storedPages,
            Map<UUID, Map<UUID, String>> storedLists) {
        Set<UUID> ids = products.stream()
                .flatMap(product -> product.content().categoryIds().stream())
                .map(CategoryId::value)
                .collect(Collectors.toSet());
        storedLists.values().forEach(lists -> ids.addAll(lists.keySet()));
        storedPages.stream()
                .map(ProductPageViewRecord::getPrimaryCategoryId)
                .filter(Objects::nonNull)
                .forEach(ids::add);
        return CategoryTree.above(dsl, ids);
    }

    /** The categories of the product and everything they are inside. */
    private static Map<UUID, String> listsOf(Product product, CategoryTree categories) {
        List<UUID> own =
                product.content().categoryIds().stream().map(CategoryId::value).toList();
        return categories.withAbove(own).stream()
                .collect(Collectors.toMap(
                        Function.identity(), category -> product.content().name()));
    }

    private ProductPageViewRecord pageRow(
            Product product, Map<UUID, Brand> brands, CategoryTree categories, Map<String, Picture> ready) {
        BrandId brand = product.content().brandId();
        CategoryId primary = product.content().primaryCategoryId();
        ProductPageView page = ProductPageView.of(
                product,
                brand == null ? null : brands.get(brand.value()),
                categories.pathTo(primary),
                descriptions.withPictures(product.content().descriptionHtml(), ready),
                ready);
        ProductPageViewRecord row = new ProductPageViewRecord();
        row.setProductId(product.id().value());
        row.setSlug(product.content().slug());
        row.setPrimaryCategoryId(primary == null ? null : primary.value());
        row.setBrandId(brand == null ? null : brand.value());
        row.setCard(JSONB.valueOf(json.writeValueAsString(ProductCardView.of(page))));
        row.setPage(JSONB.valueOf(json.writeValueAsString(page)));
        return row;
    }

    /** The slug is in the page as well. */
    private boolean samePage(@Nullable ProductPageViewRecord one, @Nullable ProductPageViewRecord other) {
        if (one == null || other == null) {
            return one == null && other == null;
        }
        return tree(one.getPage()).equals(tree(other.getPage())) && sameInLists(one, other);
    }

    /**
     * Whether other pages show the product as before: what they show is its card, and the related products are chosen and
     * ordered by primary category, brand and id (see {@code JooqProductPages.findRelated}).
     */
    private boolean sameInLists(ProductPageViewRecord one, ProductPageViewRecord other) {
        return Objects.equals(one.getPrimaryCategoryId(), other.getPrimaryCategoryId())
                && Objects.equals(one.getBrandId(), other.getBrandId())
                && sameCard(one, other);
    }

    /** Also what the page with all products shows of it, which has every product with a page. */
    private boolean sameCard(@Nullable ProductPageViewRecord one, @Nullable ProductPageViewRecord other) {
        if (one == null || other == null) {
            return one == null && other == null;
        }
        return tree(one.getCard()).equals(tree(other.getCard()));
    }

    /** PostgreSQL gives jsonb back with other spaces and another order of the fields. */
    private JsonNode tree(JSONB stored) {
        return json.readTree(stored.data());
    }

    private Change change(Product product, Shown before, Shown after, boolean samePage, CategoryTree categories) {
        Set<String> slugs = new HashSet<>();
        if (!samePage) {
            slugs.add(product.content().slug());
            if (before.page() != null) {
                slugs.add(before.page().getSlug());
            }
        }
        return new Change(
                product.id().value(),
                slugs,
                categories.pagesOf(categoriesConcerned(before, after, categories)),
                !sameCard(before.page(), after.page()) || !sameCategories(before, after));
    }

    /**
     * The page with all products also shows how many are in each top category. A move inside one of those changes no number
     * there and counts all the same, which costs one more page to be made again.
     */
    private static boolean sameCategories(Shown one, Shown other) {
        return one.lists().keySet().equals(other.lists().keySet());
    }

    private Set<UUID> categoriesConcerned(Shown before, Shown after, CategoryTree categories) {
        ProductPageViewRecord former = before.page();
        ProductPageViewRecord current = after.page();
        if (former != null && current != null && sameInLists(former, current)) {
            // With what they are inside, even where that lists the product as before: the page of a category also shows
            // how many products each category directly inside it has.
            return categories.withAbove(differing(before.lists(), after.lists()));
        }
        Set<UUID> all = new HashSet<>(before.lists().keySet());
        all.addAll(after.lists().keySet());
        // Not in the lists when an instance of the version before them wrote the page.
        if (former != null && former.getPrimaryCategoryId() != null) {
            all.add(former.getPrimaryCategoryId());
        }
        return all;
    }

    /** The categories that only one of the two has, or that have another name in each. */
    private static Set<UUID> differing(Map<UUID, String> one, Map<UUID, String> other) {
        return Stream.concat(one.keySet().stream(), other.keySet().stream())
                .filter(category -> !Objects.equals(one.get(category), other.get(category)))
                .collect(Collectors.toSet());
    }

    private void store(List<ProductPageViewRecord> rows) {
        if (rows.isEmpty()) {
            return;
        }
        OffsetDateTime now = Utc.now(clock);
        var insert = dsl.insertInto(
                PRODUCT_PAGE_VIEW,
                PRODUCT_PAGE_VIEW.PRODUCT_ID,
                PRODUCT_PAGE_VIEW.SLUG,
                PRODUCT_PAGE_VIEW.PRIMARY_CATEGORY_ID,
                PRODUCT_PAGE_VIEW.BRAND_ID,
                PRODUCT_PAGE_VIEW.CARD,
                PRODUCT_PAGE_VIEW.PAGE,
                PRODUCT_PAGE_VIEW.REVISION,
                PRODUCT_PAGE_VIEW.UPDATED_AT);
        for (ProductPageViewRecord row : rows) {
            insert = insert.values(
                    DSL.val(row.getProductId()),
                    DSL.val(row.getSlug()),
                    DSL.val(row.getPrimaryCategoryId(), PRODUCT_PAGE_VIEW.PRIMARY_CATEGORY_ID),
                    DSL.val(row.getBrandId(), PRODUCT_PAGE_VIEW.BRAND_ID),
                    DSL.val(row.getCard()),
                    DSL.val(row.getPage()),
                    PRODUCT_PAGE_REVISION.nextval(),
                    DSL.val(now));
        }
        insert.onConflict(PRODUCT_PAGE_VIEW.PRODUCT_ID)
                .doUpdate()
                .setNonPrimaryKeyToExcluded()
                .execute();
    }

    private void delete(List<UUID> ids) {
        if (!ids.isEmpty()) {
            dsl.deleteFrom(PRODUCT_PAGE_VIEW)
                    .where(PRODUCT_PAGE_VIEW.PRODUCT_ID.in(ids))
                    .execute();
        }
    }
}
