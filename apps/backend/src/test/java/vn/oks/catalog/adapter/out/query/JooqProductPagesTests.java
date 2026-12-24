package vn.oks.catalog.adapter.out.query;

import static org.assertj.core.api.Assertions.assertThat;
import static vn.oks.catalog.CatalogTestData.unique;
import static vn.oks.catalog.ContentBuilder.content;
import static vn.oks.catalog.ContentBuilder.full;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Supplier;
import java.util.stream.Stream;
import org.jooq.DSLContext;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.annotation.Transactional;
import vn.oks.catalog.CatalogStorageTest;
import vn.oks.catalog.CatalogTestData;
import vn.oks.catalog.ContentBuilder;
import vn.oks.catalog.application.ProductCardView;
import vn.oks.catalog.application.ProductPageView;
import vn.oks.catalog.application.port.out.ProductPages;
import vn.oks.catalog.domain.Brand;
import vn.oks.catalog.domain.BrandId;
import vn.oks.catalog.domain.Category;
import vn.oks.catalog.domain.Product;
import vn.oks.catalog.domain.ProductStatus;

@CatalogStorageTest
@Transactional
class JooqProductPagesTests {

    @Autowired
    private ProductPages pages;

    @Autowired
    private CatalogTestData data;

    @Autowired
    private DSLContext dsl;

    private Brand siemens;
    private Brand omron;
    private Category plc;
    private Category pumps;

    @BeforeEach
    void taxonomy() {
        siemens = data.brand("Siemens");
        omron = data.brand("Omron");
        plc = data.category("PLC", null);
        pumps = data.category("Pumps", null);
    }

    @Test
    void anUnknownSlugHasNoPageAndNothingRelated() {
        assertThat(pages.findBySlug(unique("unknown"))).isEmpty();
        assertThat(pages.findRelated(unique("unknown"))).isEmpty();
    }

    @Test
    void aRelatedProductComesAsItsCard() {
        Product product = data.shown(content().primary(plc));
        Product other = data.shown(full(siemens, plc, pumps));

        assertThat(pages.findRelated(slug(product)))
                .containsExactly(ProductCardView.of(ProductPageView.of(
                        other, siemens, List.of(plc), other.content().descriptionHtml(), Map.of())));
    }

    @Test
    void sameBrandComesFirstAndFiveAreEnough() {
        // Stored in turns, so that neither the time nor the id puts them in the wanted order.
        Product product = data.shown(content().primary(plc).brand(siemens));
        Product omron1 = data.shown(content().primary(plc).brand(omron));
        Product siemens1 = data.shown(content().primary(plc).brand(siemens));
        Product unbranded = data.shown(content().primary(plc));
        Product siemens2 = data.shown(content().primary(plc).brand(siemens));
        Product omron2 = data.shown(content().primary(plc).brand(omron));
        data.shown(content().primary(plc));

        List<UUID> related = related(product);

        assertThat(related).hasSize(5);
        assertThat(related.subList(0, 2)).containsExactlyInAnyOrder(id(siemens1), id(siemens2));
        assertThat(related.subList(2, 5)).containsExactlyInAnyOrder(id(omron1), id(omron2), id(unbranded));
        assertThat(related(product)).isEqualTo(related);
    }

    @Test
    void aBrandWithEnoughProductsLeavesNoRoomForOthers() {
        data.shown(content().primary(plc).brand(omron));
        Product product = data.shown(content().primary(plc).brand(siemens));
        List<UUID> sameBrand = shown(6, () -> content().primary(plc).brand(siemens));

        assertThat(related(product)).hasSize(5).isSubsetOf(sameBrand);
    }

    /** What most products of the former site are like. */
    @Test
    void aProductWithoutABrandHasRelatedOnesToo() {
        Product product = data.shown(content().primary(plc));
        List<UUID> unbranded = shown(2, () -> content().primary(plc));
        Product branded = data.shown(content().primary(plc).brand(siemens));

        assertThat(related(product)).containsExactlyInAnyOrder(unbranded.get(0), unbranded.get(1), id(branded));
    }

    @Test
    void onlyPublishedProductsOfThePrimaryCategoryAreRelated() {
        Product product = data.shown(content().primary(plc));
        data.shown(content().primary(plc).status(ProductStatus.DRAFT));
        data.shown(content().primary(pumps).categories(plc.id()));

        assertThat(related(product)).isEmpty();
    }

    @Test
    void aProductWithoutACategoryHasNothingRelated() {
        Product product = data.shown(content().brand(siemens));
        data.shown(content().brand(siemens));

        assertThat(related(product)).isEmpty();
    }

    /** Whatever the brand of the product, and whether it has one: the order is that of one sorted list. */
    @Test
    void theOrderIsSameBrandThenBrandThenIdWithTheUnbrandedLast() {
        List<Product> all = new ArrayList<>();
        Map<@Nullable Brand, Integer> counts = new HashMap<>();
        counts.put(null, 3);
        counts.put(siemens, 7);
        counts.put(omron, 1);
        counts.put(data.brand("ABB"), 2);
        counts.put(data.brand("Festo"), 4);
        counts.forEach((brand, count) -> {
            for (int i = 0; i < count; i++) {
                all.add(data.shown(content().primary(plc).brand(brand)));
            }
        });

        for (Product product : all) {
            assertThat(related(product))
                    .isEqualTo(all.stream()
                            .filter(other -> other != product)
                            .sorted(Comparator.comparing((Product other) -> !hasBrandOf(product, other))
                                    .thenComparing(JooqProductPagesTests::brandKey)
                                    .thenComparing(other -> id(other).toString()))
                            .limit(5)
                            .map(JooqProductPagesTests::id)
                            .toList());
        }
    }

    private static boolean hasBrandOf(Product product, Product other) {
        BrandId brand = product.content().brandId();
        return brand != null && brand.equals(other.content().brandId());
    }

    /** As PostgreSQL sorts: a UUID by its bytes, which Java does not, and null last. */
    private static String brandKey(Product product) {
        BrandId brand = product.content().brandId();
        return brand == null ? "~" : brand.value().toString();
    }

    /** The bulk is in the way in turn: before the others in the index, after them, and as what has no brand. */
    @ParameterizedTest
    @CsvSource(
            nullValues = "none",
            value = {"1, 1", "1, 2", "1, none", "3, 3", "3, 2", "3, none", "none, none", "none, 1", "none, 3"})
    void theWorkDoesNotGrowWithTheCategory(@Nullable Integer bulkBrand, @Nullable Integer ownBrand) {
        String slug = unique("asked");
        bulk(2_000, bulkBrand);
        for (Integer few : new Integer[] {1, 2, 3, null}) {
            bulk(6, few);
        }
        addPage(slug, ownBrand);

        long before = rowsRead();
        assertThat(pages.findRelated(slug)).hasSize(5);

        assertThat(rowsRead() - before).isBetween(1L, 100L);
    }

    private static @Nullable UUID brandNumber(@Nullable Integer number) {
        return number == null ? null : new UUID(0x7000L, 0x8000_0000_0000_0000L + number);
    }

    private void bulk(int count, @Nullable Integer brand) {
        insertPages("bulk-" + UUID.randomUUID() + "-", count, brand);
    }

    private void addPage(String slug, @Nullable Integer brand) {
        insertPages(slug, 1, brand);
        dsl.execute("update catalog.product_page_view set slug = ? where slug = ?", slug, slug + 1);
    }

    private void insertPages(String prefix, int count, @Nullable Integer brand) {
        dsl.execute("""
                insert into catalog.products
                    (id, name, slug, status, primary_category_id, specs, version, created_at, updated_at)
                select gen_random_uuid(), 'Bulk', ? || i, 'PUBLISHED', ?::uuid, '[]', 0, now(), now()
                from generate_series(1, ?) i""", prefix, plc.id().value(), count);
        dsl.execute("""
                insert into catalog.product_page_view
                    (product_id, slug, primary_category_id, brand_id, card, page, revision, updated_at)
                select id, slug, primary_category_id, ?::uuid, jsonb_build_object('name', repeat('x', 300)),
                    '{}', 1, now()
                from catalog.products where starts_with(slug, ?)""", brandNumber(brand), prefix);
    }

    /** Counted by PostgreSQL for this transaction, whichever way it reads them. */
    private long rowsRead() {
        return dsl.fetchSingle("""
                        select seq_tup_read + coalesce(idx_tup_fetch, 0)
                        from pg_stat_xact_user_tables
                        where relid = 'catalog.product_page_view'::regclass""").get(0, Long.class);
    }

    private List<UUID> shown(int count, Supplier<ContentBuilder> each) {
        return Stream.generate(each)
                .limit(count)
                .map(builder -> id(data.shown(builder)))
                .toList();
    }

    private List<UUID> related(Product product) {
        return pages.findRelated(slug(product)).stream()
                .map(ProductCardView::id)
                .toList();
    }

    private static String slug(Product product) {
        return product.content().slug();
    }

    private static UUID id(Product product) {
        return product.id().value();
    }
}
