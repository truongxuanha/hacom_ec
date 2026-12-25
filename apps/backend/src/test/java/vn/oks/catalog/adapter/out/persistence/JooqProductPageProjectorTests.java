package vn.oks.catalog.adapter.out.persistence;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;
import static org.junit.jupiter.api.DynamicTest.dynamicTest;
import static vn.oks.catalog.CatalogTestData.unique;
import static vn.oks.catalog.ContentBuilder.content;
import static vn.oks.catalog.ContentBuilder.full;
import static vn.oks.catalog.ContentBuilder.like;
import static vn.oks.catalog.ContentBuilder.vnd;
import static vn.oks.jooq.catalog.Tables.CATEGORIES;
import static vn.oks.jooq.catalog.Tables.CATEGORY_PRODUCTS;
import static vn.oks.jooq.catalog.Tables.PRODUCT_PAGE_VIEW;
import static vn.oks.jooq.catalog.Tables.PRODUCT_PICTURES;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import org.jooq.DSLContext;
import org.jooq.JSONB;
import org.jooq.Query;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.transaction.TestTransaction;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.annotation.Transactional;
import vn.oks.catalog.CatalogStorageTest;
import vn.oks.catalog.CatalogTestData;
import vn.oks.catalog.ContentBuilder;
import vn.oks.catalog.PageTestPictures;
import vn.oks.catalog.StatementCounter;
import vn.oks.catalog.application.ProductPage;
import vn.oks.catalog.application.ProductPageView;
import vn.oks.catalog.application.ProductPageView.BrandView;
import vn.oks.catalog.application.ProductPageView.CategoryView;
import vn.oks.catalog.application.ProductPageView.ImageView;
import vn.oks.catalog.application.port.out.ProductPageProjector;
import vn.oks.catalog.application.port.out.ProductPages;
import vn.oks.catalog.application.port.out.ProductRepository;
import vn.oks.catalog.domain.Brand;
import vn.oks.catalog.domain.Category;
import vn.oks.catalog.domain.Category.Content;
import vn.oks.catalog.domain.HttpsUrl;
import vn.oks.catalog.domain.MediaItem;
import vn.oks.catalog.domain.Product;
import vn.oks.catalog.domain.ProductId;
import vn.oks.catalog.domain.ProductStatus;
import vn.oks.catalog.domain.Variant;
import vn.oks.catalog.domain.VariantId;
import vn.oks.catalog.events.ProductsChanged.CategoryPage;
import vn.oks.catalog.events.ProductsChanged.Change;
import vn.oks.jooq.catalog.tables.records.ProductPageViewRecord;

@CatalogStorageTest
@Transactional
class JooqProductPageProjectorTests {

    @Autowired
    private ProductPageProjector projector;

    @Autowired
    private ProductPages pages;

    @Autowired
    private ProductRepository products;

    @Autowired
    private CatalogTestData data;

    @Autowired
    private PageTestPictures pictures;

    @Autowired
    private StatementCounter statements;

    @Autowired
    private DSLContext dsl;

    private Brand brand;
    private Category top;
    private Category middle;
    private Category bottom;
    private Category elsewhere;

    @BeforeEach
    void taxonomy() {
        brand = data.brand("Siemens");
        top = data.category("Top", null);
        middle = data.category("Middle", top);
        bottom = data.category("Bottom", middle);
        elsewhere = data.category("Elsewhere", null);
    }

    @Test
    void aPublishedProductHasItsPage() {
        Product product = data.product(full(brand, bottom, elsewhere));

        List<Change> changes = data.rebuild(product);

        assertThat(changes)
                .containsExactly(listed(product, Set.of(slugOf(product)), Set.of(top, middle, bottom, elsewhere)));
        assertThat(pageOf(product).content())
                .isEqualTo(ProductPageView.of(
                        product,
                        brand,
                        List.of(top, middle, bottom),
                        product.content().descriptionHtml(),
                        Map.of()));
        ProductPageViewRecord row = rowOf(product);
        assertThat(row.getPrimaryCategoryId()).isEqualTo(bottom.id().value());
        assertThat(row.getBrandId()).isEqualTo(brand.id().value());
    }

    @Test
    void aPublishedProductWithNothingOptionalHasItsPage() {
        Product product = data.product(content());

        assertThat(data.rebuild(product)).containsExactly(listed(product, Set.of(slugOf(product)), Set.of()));

        assertThat(pageOf(product).content()).isEqualTo(ProductPageView.of(product, null, List.of(), null, Map.of()));
    }

    @Test
    void aDraftHasNoPage() {
        Product product = data.product(content().status(ProductStatus.DRAFT));

        assertThat(data.rebuild(product)).isEmpty();

        assertThat(hasRow(product)).isFalse();
    }

    /** What the page of a category lists: the products of the categories inside it as well. */
    @Test
    void aProductIsListedInItsCategoriesAndEverythingTheyAreInside() {
        Product product = data.shown(content().name("Áp tô mát").primary(bottom));

        assertListed(product, bottom, middle, top);
    }

    @Test
    void aProductOfACategoryAndOfOneInsideItIsListedOnceInEach() {
        Product product = data.shown(content().primary(bottom).categories(top.id(), elsewhere.id()));

        assertListed(product, bottom, middle, top, elsewhere);
    }

    @Test
    void aDraftIsNotListed() {
        assertListed(data.shown(content().status(ProductStatus.DRAFT).primary(bottom)));
    }

    @Test
    void theListsHaveTheNewName() {
        Product product = data.shown(content().name("Old").primary(middle));

        data.edit(product, like(product.content()).name("New"));

        assertThat(namesInLists(product)).isEqualTo(Map.of(idOf(middle), "New", idOf(top), "New"));
        assertThat(rowOf(product).getName()).isEqualTo("New");
    }

    @Test
    void aProductTakenOutOfACategoryLeavesEverythingThatIsInside() {
        Product product = data.shown(content().primary(elsewhere).categories(bottom.id()));
        assertListed(product, elsewhere, bottom, middle, top);

        assertThat(data.edit(product, like(product.content()).categories()))
                .containsExactly(listed(product, Set.of(), Set.of(bottom, middle, top)));

        assertListed(product, elsewhere);
    }

    @Test
    void thePageGoesAwayWithThePublication() {
        Product product = data.shown(content().primary(bottom));

        List<Change> changes = data.edit(product, like(product.content()).status(ProductStatus.DRAFT));

        assertThat(changes).containsExactly(listed(product, Set.of(slugOf(product)), Set.of(top, middle, bottom)));
        assertThat(hasRow(product)).isFalse();
        assertListed(product);
        assertThat(data.rebuild(product)).isEmpty();
    }

    /** The ETag of the page is made from it: a browser that still has the first page must not be told it is current. */
    @Test
    void theRevisionGoesOnAfterThePageWasAway() {
        Product product = data.shown(content());
        long first = pageOf(product).revision();
        data.edit(product, like(product.content()).status(ProductStatus.DRAFT));

        data.edit(product, like(product.content()).name("Other"));

        assertThat(pageOf(product).revision()).isGreaterThan(first);
    }

    @Test
    void anEditRaisesTheRevision() {
        Product product = data.shown(content());
        long before = pageOf(product).revision();

        List<Change> changes = data.edit(product, like(product.content()).summary("New"));

        assertThat(changes).hasSize(1);
        assertThat(pageOf(product).content().summary()).isEqualTo("New");
        assertThat(pageOf(product).revision()).isGreaterThan(before);
    }

    @Test
    void theSameContentKeepsItsRevision() {
        Product product = data.shown(full(brand, bottom, elsewhere));
        ProductPageViewRecord before = rowOf(product);
        List<String> places = placesOfRows(product);

        assertThat(data.rebuild(product)).isEmpty();

        assertThat(rowOf(product)).isEqualTo(before);
        assertThat(placesOfRows(product)).hasSize(5).isEqualTo(places);
    }

    /** Stored with the product, but nothing the public sees. */
    @Test
    void aChangeThatIsNotShownAnywhereKeepsTheRevision() {
        Variant variant = variant(VariantId.newId(), "Hidden", "H-1", "1", false);
        Product product = data.shown(content().primary(bottom).variants(variant));
        ProductPageViewRecord before = rowOf(product);

        assertThat(data.edit(
                        product, like(product.content()).variants(variant(variant.id(), "Hidden", "H-1", "2", false))))
                .isEmpty();

        assertThat(rowOf(product)).isEqualTo(before);
    }

    /** Its page does not show them, so nobody has to fetch that again; their own pages are different. */
    @Test
    void aFurtherCategoryIsReportedWithWhatItIsInsideAndKeepsTheRevision() {
        Product product = data.shown(content().primary(elsewhere));
        ProductPageViewRecord before = rowOf(product);

        assertThat(data.edit(product, like(product.content()).categories(middle.id())))
                .containsExactly(listed(product, Set.of(), Set.of(middle, top)));

        assertThat(rowOf(product)).isEqualTo(before);
        assertListed(product, elsewhere, middle, top);
    }

    /** The parent lists the same products as before, but also shows how many are in each category directly inside it. */
    @Test
    void aFurtherCategoryIsReportedWithAParentThatHadTheProductAlready() {
        Category sibling = data.category("Sibling", middle);
        Product product = data.shown(content().primary(bottom));

        assertThat(data.edit(product, like(product.content()).categories(sibling.id())))
                .containsExactly(listed(product, Set.of(), Set.of(sibling, middle, top)));
        assertThat(data.edit(product, like(product.content()).categories()))
                .containsExactly(listed(product, Set.of(), Set.of(sibling, middle, top)));
    }

    /** The card is the same, but the page with all products also shows how many are in each top category. */
    @Test
    void aMoveFromOneTopCategoryToAnotherChangesThePageOfAllProducts() {
        Product product = data.shown(content().primary(top));

        assertThat(data.edit(product, like(product.content()).categories().primary(elsewhere)))
                .containsExactly(listed(product, Set.of(slugOf(product)), Set.of(top, elsewhere)));
    }

    /** An instance of the previous version writes the pages and does not know the lists. */
    @Test
    void listsThatThePreviousVersionLeftBehindAreCorrected() {
        Product unknown = data.shown(content().name("Right").primary(bottom));
        dsl.deleteFrom(CATEGORY_PRODUCTS)
                .where(CATEGORY_PRODUCTS.PRODUCT_ID.eq(unknown.id().value()))
                .execute();
        Product renamed = data.shown(content().name("Right").primary(elsewhere));
        dsl.update(CATEGORY_PRODUCTS)
                .set(CATEGORY_PRODUCTS.NAME, "Stale")
                .where(CATEGORY_PRODUCTS.PRODUCT_ID.eq(renamed.id().value()))
                .execute();
        long revision = pageOf(unknown).revision();

        assertThat(data.rebuild(unknown, renamed))
                .containsExactlyInAnyOrder(
                        listed(unknown, Set.of(), Set.of(bottom, middle, top)),
                        change(renamed, Set.of(), Set.of(elsewhere)));

        assertListed(unknown, bottom, middle, top);
        assertListed(renamed, elsewhere);
        assertThat(pageOf(unknown).revision()).isEqualTo(revision);
    }

    /** The page of the previous version can be of another primary category than the lists say. */
    @Test
    void thePrimaryCategoryOfAPageWithoutListsIsReported() {
        Product product = data.shown(content().primary(bottom));
        dsl.deleteFrom(CATEGORY_PRODUCTS)
                .where(CATEGORY_PRODUCTS.PRODUCT_ID.eq(product.id().value()))
                .execute();

        assertThat(data.edit(product, like(product.content()).categories().primary(elsewhere)))
                .containsExactly(listed(product, Set.of(slugOf(product)), Set.of(bottom, elsewhere)));
    }

    /** With only the columns the previous version knows. */
    @Test
    void thePreviousVersionCanStillWritePages() {
        Product product = data.shown(content().name("Old").primary(bottom));

        dsl.update(PRODUCT_PAGE_VIEW)
                .set(PRODUCT_PAGE_VIEW.CARD, JSONB.valueOf("{\"name\": \"New\"}"))
                .where(PRODUCT_PAGE_VIEW.PRODUCT_ID.eq(product.id().value()))
                .execute();
        assertThat(rowOf(product).getName()).isEqualTo("New");

        dsl.deleteFrom(PRODUCT_PAGE_VIEW)
                .where(PRODUCT_PAGE_VIEW.PRODUCT_ID.eq(product.id().value()))
                .execute();
        assertListed(product);
    }

    @Test
    void namesAreInTheOrderOfVietnamese() {
        Stream.of("Ổ cắm", "Dao", "Ampe", "Đèn", "Áo", "Ong", "Ắc quy")
                .forEach(name -> data.shown(content().name(name).primary(elsewhere)));
        List<String> ordered = List.of("Ampe", "Áo", "Ắc quy", "Dao", "Đèn", "Ong", "Ổ cắm");

        assertThat(dsl.select(CATEGORY_PRODUCTS.NAME)
                        .from(CATEGORY_PRODUCTS)
                        .where(CATEGORY_PRODUCTS.CATEGORY_ID.eq(idOf(elsewhere)))
                        .orderBy(CATEGORY_PRODUCTS.NAME)
                        .fetch(CATEGORY_PRODUCTS.NAME))
                .isEqualTo(ordered);
        assertThat(dsl.select(PRODUCT_PAGE_VIEW.NAME)
                        .from(PRODUCT_PAGE_VIEW)
                        .where(PRODUCT_PAGE_VIEW.PRIMARY_CATEGORY_ID.eq(idOf(elsewhere)))
                        .orderBy(PRODUCT_PAGE_VIEW.NAME)
                        .fetch(PRODUCT_PAGE_VIEW.NAME))
                .isEqualTo(ordered);
    }

    @Test
    void aMoveNamesTheSlugsAndCategoriesBeforeAndAfter() {
        Product product = data.shown(content().primary(bottom));
        String newSlug = unique("moved");

        assertThat(data.edit(
                        product,
                        like(product.content()).slug(newSlug).categories().primary(elsewhere)))
                .containsExactly(
                        listed(product, Set.of(slugOf(product), newSlug), Set.of(bottom, middle, top, elsewhere)));

        assertThat(pages.findBySlug(slugOf(product))).isEmpty();
        assertThat(pages.findBySlug(newSlug)).isPresent();
        assertThat(rowOf(product).getPrimaryCategoryId())
                .isEqualTo(elsewhere.id().value());
    }

    /** An edit of a product that has a brand, a category, one picture and this variant. */
    @FunctionalInterface
    private interface Edit {
        ContentBuilder of(ContentBuilder content, Variant variant);
    }

    /** What a list of products shows of one of them, and what the related products are ordered by. */
    @TestFactory
    Stream<DynamicTest> whatOtherPagesShowOfAProductNamesItsCategories() {
        Map<String, Edit> edits = new LinkedHashMap<>();
        edits.put("name", (content, variant) -> content.name("Other"));
        edits.put("slug", (content, variant) -> content.slug(unique("other")));
        edits.put("brand", (content, variant) -> content.brand(data.brand("Omron")));
        // The card is the same, but not the place among the related products.
        edits.put("brand of the same name", (content, variant) -> content.brand(data.brand("Siemens")));
        edits.put("no brand", (content, variant) -> content.brand(null));
        edits.put("price", (content, variant) -> content.variants(variant(variant.id(), "Small", "S-1", "2", true)));
        edits.put(
                "hidden price",
                (content, variant) -> content.variants(variant(variant.id(), "Small", "S-1", "1", false)));
        edits.put("sku", (content, variant) -> content.variants(variant(variant.id(), "Small", "S-2", "1", true)));
        edits.put(
                "another first variant",
                (content, variant) -> content.variants(variant(VariantId.newId(), "Small", "S-1", "1", true), variant));
        edits.put(
                "first picture",
                (content, variant) ->
                        content.media(picture("https://cdn.oks.vn/two.jpg"), picture("https://cdn.oks.vn/one.jpg")));
        edits.put("draft", (content, variant) -> content.status(ProductStatus.DRAFT));
        return changesBy(
                edits, pagesOf(Set.of(bottom, middle, top, elsewhere)), edit -> !edit.equals("brand of the same name"));
    }

    /** Otherwise every edit would empty the cache of a whole category. */
    @TestFactory
    Stream<DynamicTest> whatOnlyItsOwnPageShowsNamesNoCategory() {
        Map<String, Edit> edits = new LinkedHashMap<>();
        edits.put("summary", (content, variant) -> content.summary("New"));
        edits.put("description", (content, variant) -> content.description("<p>New</p>"));
        edits.put(
                "further variant",
                (content, variant) -> content.variants(variant, variant(VariantId.newId(), "Large", "L-1", "9", true)));
        edits.put(
                "name of the variant",
                (content, variant) -> content.variants(variant(variant.id(), "Tiny", "S-1", "1", true)));
        edits.put(
                "further picture",
                (content, variant) ->
                        content.media(picture("https://cdn.oks.vn/one.jpg"), picture("https://cdn.oks.vn/two.jpg")));
        return changesBy(edits, Set.of(), edit -> false);
    }

    private Stream<DynamicTest> changesBy(
            Map<String, Edit> edits, Set<CategoryPage> categories, Predicate<String> listed) {
        return edits.entrySet().stream()
                .map(edit -> dynamicTest(edit.getKey(), () -> {
                    Variant variant = variant(VariantId.newId(), "Small", "S-1", "1", true);
                    Product product = data.shown(content()
                            .primary(bottom)
                            .categories(elsewhere.id())
                            .brand(brand)
                            .variants(variant)
                            .media(picture("https://cdn.oks.vn/one.jpg")));

                    assertThat(data.edit(product, edit.getValue().of(like(product.content()), variant)))
                            .singleElement()
                            .extracting(Change::categories, Change::listed)
                            .containsExactly(categories, listed.test(edit.getKey()));
                }));
    }

    private static Variant variant(VariantId id, String name, String sku, String price, boolean priceVisible) {
        return new Variant(id, name, sku, vnd(price), priceVisible, null);
    }

    @Test
    void renamingABrandRebuildsItsProductsAndNoOthers() {
        Product one = data.shown(content().brand(brand));
        Product two = data.shown(content().brand(brand));
        Product draft = data.shown(content().brand(brand).status(ProductStatus.DRAFT));
        Product ofAnother = data.shown(content().brand(data.brand("Omron")));
        Product ofNone = data.shown(content());
        long revisionOfOne = pageOf(one).revision();
        long revisionOfTwo = pageOf(two).revision();
        ProductPageViewRecord another = rowOf(ofAnother);
        ProductPageViewRecord none = rowOf(ofNone);
        data.rename(brand, "Siemens AG");

        List<Change> changes = projector.rebuildOfBrands(List.of(brand.id()));

        assertThat(changes)
                .extracting(Change::productId)
                .containsExactlyInAnyOrder(one.id().value(), two.id().value());
        assertThat(pageOf(one).revision()).isGreaterThan(revisionOfOne);
        assertThat(pageOf(two).revision()).isGreaterThan(revisionOfTwo);
        assertThat(pageOf(one).content().brand())
                .isEqualTo(new BrandView(brand.id().value(), "Siemens AG"));
        assertThat(rowOf(one).getCard().data()).contains("Siemens AG");
        assertThat(hasRow(draft)).isFalse();
        assertThat(rowOf(ofAnother)).isEqualTo(another);
        assertThat(rowOf(ofNone)).isEqualTo(none);
    }

    @Test
    void changingACategoryRebuildsEverythingBelowIt() {
        Product inTop = data.shown(content().primary(top));
        Product inMiddle = data.shown(content().primary(middle));
        Product inBottom = data.shown(content().primary(bottom));
        // Belongs to the category too, but has another in its breadcrumb.
        Product beside = data.shown(content().primary(elsewhere).categories(middle.id()));
        String slug = unique("renamed");
        data.change(middle, new Content("Renamed", slug, top.id(), 0, null, null));

        List<Change> changes = projector.rebuildOfCategories(List.of(middle.id()));

        assertThat(changes)
                .containsExactlyInAnyOrder(
                        change(inMiddle, Set.of(slugOf(inMiddle)), Set.of()),
                        change(inBottom, Set.of(slugOf(inBottom)), Set.of()));
        assertThat(pageOf(inBottom).content().breadcrumb())
                .containsExactly(
                        crumb(top, "Top", top.content().slug()),
                        crumb(middle, "Renamed", slug),
                        crumb(bottom, "Bottom", bottom.content().slug()));
        assertThat(pageOf(inTop).content().breadcrumb()).hasSize(1);
        assertThat(pageOf(beside).content().breadcrumb()).hasSize(1);
    }

    @Test
    void movingACategoryMovesTheBreadcrumbsBelowIt() {
        Product product = data.shown(content().primary(bottom));
        data.change(middle, new Content("Middle", middle.content().slug(), elsewhere.id(), 0, null, null));

        assertThat(projector.rebuildOfCategories(List.of(middle.id()))).hasSize(1);

        assertThat(pageOf(product).content().breadcrumb())
                .extracting(CategoryView::name)
                .containsExactly("Elsewhere", "Middle", "Bottom");
    }

    /** The address of a category is the one it has now, also for the products of the same change. */
    @Test
    void aCategoryWithAnotherSlugIsNamedWithTheNewOne() {
        Product product = data.shown(content().primary(elsewhere));
        String slug = unique("renamed");
        data.change(elsewhere, new Content("Elsewhere", slug, null, 0, null, null));

        assertThat(data.edit(product, like(product.content()).name("Other")))
                .singleElement()
                .extracting(Change::categories)
                .isEqualTo(Set.of(new CategoryPage(idOf(elsewhere), slug)));
    }

    /** Whatever the product has in its breadcrumb. */
    @Test
    void movingACategoryMovesTheProductsThatAreOnlyBesideInItToo() {
        Category target = data.category("Target", null);
        Product beside = data.shown(content().primary(elsewhere).categories(bottom.id()));
        Product inBoth = data.shown(content().primary(elsewhere).categories(bottom.id(), top.id()));
        ProductPageViewRecord before = rowOf(beside);
        data.change(middle, new Content("Middle", middle.content().slug(), target.id(), 0, null, null));

        assertThat(projector.rebuildOfCategories(List.of(middle.id())))
                .containsExactlyInAnyOrder(
                        listed(beside, Set.of(), Set.of(top, target)), listed(inBoth, Set.of(), Set.of(target)));

        assertListed(beside, elsewhere, bottom, middle, target);
        assertListed(inBoth, elsewhere, bottom, middle, target, top);
        assertThat(rowOf(beside)).isEqualTo(before);
    }

    /** The repository refuses to store one; if it is there all the same, a rebuild must still end. */
    @Test
    void aLoopOfCategoriesDoesNotKeepTheRebuildRunning() {
        Product product = data.product(content().primary(bottom));
        dsl.update(CATEGORIES)
                .set(CATEGORIES.PARENT_ID, bottom.id().value())
                .where(CATEGORIES.ID.eq(top.id().value()))
                .execute();

        assertThat(projector.rebuildOfCategories(List.of(top.id()))).hasSize(1);

        assertThat(pageOf(product).content().breadcrumb())
                .extracting(CategoryView::name)
                .containsExactly("Top", "Middle", "Bottom");
        assertListed(product, top, middle, bottom);
    }

    /** The place among its neighbours is not on any product page. */
    @Test
    void reorderingCategoriesChangesNoPage() {
        Product product = data.shown(content().primary(bottom));
        ProductPageViewRecord before = rowOf(product);
        data.change(middle, new Content("Middle", middle.content().slug(), top.id(), 7, null, null));

        assertThat(projector.rebuildOfCategories(List.of(middle.id()))).isEmpty();

        assertThat(rowOf(product)).isEqualTo(before);
    }

    @Test
    void aHiddenPriceIsNowhereInThePageOrTheCard() {
        Variant hidden = new Variant(VariantId.newId(), "Hidden", "H-1", vnd("987654321"), false, null);
        Variant shown = new Variant(VariantId.newId(), "Shown", "S-1", vnd("1250000"), true, null);
        Product product = data.shown(content().variants(hidden, shown));

        ProductPageViewRecord row = rowOf(product);

        assertThat(row.getPage().data()).contains("1250000").doesNotContain("987654321");
        assertThat(row.getCard().data()).doesNotContain("987654321").doesNotContain("amount");
        assertThat(pageOf(product).content().variants().getFirst().price()).isNull();
        assertThat(pageOf(product).content().variants().getLast().price()).isEqualTo(shown.price());
    }

    @Test
    void hidingAPriceTakesItOffThePage() {
        Variant shown = new Variant(VariantId.newId(), null, "S-1", vnd("1250000"), true, null);
        Product product = data.shown(content().variants(shown));
        assertThat(rowOf(product).getCard().data()).contains("1250000");

        Variant hidden = new Variant(shown.id(), null, "S-1", shown.price(), false, null);
        assertThat(data.edit(product, like(product.content()).variants(hidden))).hasSize(1);

        assertThat(rowOf(product).getPage().data()).doesNotContain("1250000");
        assertThat(rowOf(product).getCard().data()).doesNotContain("1250000");
    }

    @Test
    void theNumberOfStatementsDoesNotGrowWithTheProducts() {
        List<ProductId> two = products(2);
        List<ProductId> fifty = products(50);

        int forTwo = statements.during(() -> assertThat(projector.rebuild(two)).hasSize(2));
        int forFifty =
                statements.during(() -> assertThat(projector.rebuild(fifty)).hasSize(50));

        assertThat(forFifty).isEqualTo(forTwo).isEqualTo(15);
    }

    @Test
    void norWithTheProductsOfACategoryThatMoves() {
        Category one = data.category("One", top);
        Category other = data.category("Other", top);
        IntStream.range(0, 2)
                .forEach(i -> data.shown(content().primary(elsewhere).categories(one.id())));
        IntStream.range(0, 50)
                .forEach(i -> data.shown(content().primary(elsewhere).categories(other.id())));
        data.change(one, new Content("One", one.content().slug(), bottom.id(), 0, null, null));
        data.change(other, new Content("Other", other.content().slug(), bottom.id(), 0, null, null));

        int forTwo = statements.during(() ->
                assertThat(projector.rebuildOfCategories(List.of(one.id()))).hasSize(2));
        int forFifty = statements.during(() ->
                assertThat(projector.rebuildOfCategories(List.of(other.id()))).hasSize(50));

        assertThat(forFifty).isEqualTo(forTwo);
    }

    /** More than are worked on at a time. */
    @Test
    void rebuildsAnyNumberOfProducts() {
        List<ProductId> all = products(230);

        assertThat(projector.rebuildOfBrands(List.of(brand.id())))
                .extracting(Change::productId)
                .containsExactlyInAnyOrderElementsOf(
                        all.stream().map(ProductId::value).toList());
    }

    @Test
    void theAddressesOfThePageAreRecordedAndKeptWithIt() {
        String inGallery = address("gallery");
        String inBoth = address("both");
        String inDescription = address("description") + "?a=1&b=2";
        int jobs = pictures.jobs();

        Product product = data.shown(content()
                .media(picture(inGallery), picture(inBoth))
                .description(image(inBoth) + image(inDescription.replace("&", "&amp;"))));

        assertThat(pictures.recorded(inGallery, inBoth, inDescription)).isEqualTo(3);
        assertThat(pictures.jobs()).isEqualTo(jobs + 1);
        assertThat(pictures.of(product)).containsExactlyInAnyOrder(inGallery, inBoth, inDescription);
        assertThat(pageOf(product).content().media())
                .containsExactly(
                        new ImageView(inGallery, null, null, null, List.of(), null),
                        new ImageView(inBoth, null, null, null, List.of(), null));
        assertThat(pageOf(product).content().descriptionHtml())
                .isEqualTo(product.content().descriptionHtml());
    }

    /** They must be ours before the former shop is gone, and are ready when it is published. */
    @Test
    void thePicturesOfADraftAreRecordedAndItHasNoPage() {
        String inGallery = address("draft");
        String inDescription = address("draft");
        int jobs = pictures.jobs();
        Product draft = data.product(
                content().status(ProductStatus.DRAFT).media(picture(inGallery)).description(image(inDescription)));

        assertThat(data.rebuild(draft)).isEmpty();

        assertThat(pictures.of(draft)).containsExactlyInAnyOrder(inGallery, inDescription);
        assertThat(pictures.recorded(inGallery, inDescription)).isEqualTo(2);
        assertThat(pictures.jobs()).isEqualTo(jobs + 1);
        assertThat(hasRow(draft)).isFalse();

        pictures.finish(inGallery, '1');
        assertThat(projector.rebuildUsing(List.of(inGallery))).isEmpty();
        assertThat(hasRow(draft)).isFalse();
    }

    @Test
    void aDraftThatLosesAPictureIsNoLongerFoundByIt() {
        String kept = address("kept");
        String lost = address("lost");
        Product draft = data.shown(content().status(ProductStatus.DRAFT).media(picture(kept), picture(lost)));

        assertThat(data.edit(draft, like(draft.content()).media(picture(kept)))).isEmpty();

        assertThat(pictures.of(draft)).containsExactly(kept);
    }

    @Test
    void aProductThatBecomesADraftKeepsItsPictures() {
        String url = address("hidden");
        Product product = data.shown(content().media(picture(url)));

        assertThat(data.edit(product, like(product.content()).status(ProductStatus.DRAFT)))
                .hasSize(1);

        assertThat(hasRow(product)).isFalse();
        assertThat(pictures.of(product)).containsExactly(url);
    }

    @Test
    void aDraftThatIsPublishedShowsReadyPicturesAtOnce() {
        String url = address("prepared");
        Product draft = data.shown(content().status(ProductStatus.DRAFT).media(picture(url)));
        pictures.finish(url, '1');

        data.edit(draft, like(draft.content()).status(ProductStatus.PUBLISHED));

        assertThat(pageOf(draft).content().media())
                .extracting(ImageView::fallbackUrl)
                .containsExactly(PageTestPictures.fallbackUrl('1'));
    }

    @Test
    void picturesThatAreReadyAreOnThePageAndTheProductStaysAsItIs() {
        String url = address("ready");
        String waiting = address("waiting");
        Product product = data.shown(content().media(picture(url)).description(image(url) + image(waiting)));
        pictures.finish(url, '1');

        assertThat(data.rebuild(product)).hasSize(1);

        assertThat(pageOf(product).content().media())
                .extracting(ImageView::url, ImageView::fallbackUrl)
                .containsExactly(tuple(url, PageTestPictures.fallbackUrl('1')));
        assertThat(pageOf(product).content().descriptionHtml())
                .contains(PageTestPictures.fallbackUrl('1'))
                .doesNotContain(url)
                .endsWith(image(waiting));
        assertThat(products.findById(product.id()).orElseThrow().content().descriptionHtml())
                .isEqualTo(product.content().descriptionHtml());
        assertThat(pictures.of(product)).containsExactlyInAnyOrder(url, waiting);
    }

    @Test
    void onlyPagesWithThePictureAreRebuilt() {
        String url = address("wanted");
        Product inGallery = data.shown(content().media(picture(url)));
        Product inDescription = data.shown(content().description(image(url)));
        Product without = data.shown(content().media(picture(address("other"))));
        Product former = data.shown(content().media(picture(url)));
        data.edit(former, like(former.content()).media());
        pictures.finish(url, '2');
        ProductPageViewRecord untouched = rowOf(without);

        assertThat(projector.rebuildUsing(List.of(url)))
                .extracting(Change::productId)
                .containsExactlyInAnyOrder(
                        inGallery.id().value(), inDescription.id().value());

        assertThat(rowOf(without)).isEqualTo(untouched);
        assertThat(projector.rebuildUsing(List.of(url))).isEmpty();
        assertThat(projector.rebuildUsing(List.of())).isEmpty();
    }

    /** Of the statement that is really sent. With a few rows PostgreSQL would read them all, whatever index there is. */
    @Test
    void productsAreFoundByTheirPicturesThroughTheIndex() {
        Query lookup = statements.queryDuring(
                () -> projector.rebuildUsing(List.of(address("nowhere"))), "\"product_pictures\"");
        dsl.execute("set local enable_seqscan = off");

        assertThat(dsl.explain(lookup).plan()).contains("idx_product_pictures_url");
    }

    /** As with every product stored before there was the table. Its page is the same, so nobody has to hear of it. */
    @Test
    void picturesThatWereNeverRecordedAreAddedWithoutAChangeOfThePage() {
        String url = address("forgotten");
        Product product = data.shown(content().description(image(url)));
        long before = pageOf(product).revision();
        dsl.deleteFrom(PRODUCT_PICTURES)
                .where(PRODUCT_PICTURES.PRODUCT_ID.eq(product.id().value()))
                .execute();

        assertThat(data.rebuild(product)).isEmpty();

        assertThat(pictures.of(product)).containsExactly(url);
        assertThat(pageOf(product).revision()).isEqualTo(before);
    }

    /** The index could not take it, and the media module would not either. Random, so that it cannot be compressed. */
    @Test
    void anAddressTooLongToBeRecordedDoesNotFailTheProduct() {
        String url = address(IntStream.range(0, 200)
                .mapToObj(i -> UUID.randomUUID().toString())
                .collect(Collectors.joining()));

        Product product = data.shown(content().description(image(url)));

        assertThat(pageOf(product).content().descriptionHtml()).isEqualTo(image(url));
        assertThat(pictures.of(product)).isEmpty();
        assertThat(pictures.recorded(url)).isZero();
    }

    @Test
    void nothingToRebuildIsNoChange() {
        assertThat(projector.rebuild(List.of())).isEmpty();
        assertThat(projector.rebuild(List.of(ProductId.newId()))).isEmpty();
        assertThat(projector.rebuildOfBrands(List.of())).isEmpty();
        assertThat(projector.rebuildOfCategories(List.of(bottom.id()))).isEmpty();
    }

    @Test
    void needsTheCallersTransaction() {
        TestTransaction.end();
        assertThatThrownBy(() -> projector.rebuild(List.of())).isInstanceOf(IllegalTransactionStateException.class);
        assertThatThrownBy(() -> projector.rebuildOfBrands(List.of()))
                .isInstanceOf(IllegalTransactionStateException.class);
        assertThatThrownBy(() -> projector.rebuildOfCategories(List.of()))
                .isInstanceOf(IllegalTransactionStateException.class);
        assertThatThrownBy(() -> projector.rebuildUsing(List.of()))
                .isInstanceOf(IllegalTransactionStateException.class);
    }

    private static MediaItem picture(String url) {
        return new MediaItem(new HttpsUrl(url), null, null, null);
    }

    private static String address(String name) {
        return "https://cdn.oks.vn/" + unique(name) + ".jpg";
    }

    private static String image(String escapedUrl) {
        return "<img src=\"" + escapedUrl + "\">";
    }

    private List<ProductId> products(int count) {
        return IntStream.range(0, count)
                .mapToObj(i -> data.product(full(brand, bottom, elsewhere)).id())
                .toList();
    }

    private ProductPage pageOf(Product product) {
        return pages.findBySlug(rowOf(product).getSlug()).orElseThrow();
    }

    private ProductPageViewRecord rowOf(Product product) {
        return dsl.selectFrom(PRODUCT_PAGE_VIEW)
                .where(PRODUCT_PAGE_VIEW.PRODUCT_ID.eq(product.id().value()))
                .fetchSingle();
    }

    private boolean hasRow(Product product) {
        return dsl.fetchExists(
                PRODUCT_PAGE_VIEW, PRODUCT_PAGE_VIEW.PRODUCT_ID.eq(product.id().value()));
    }

    /** In these categories and no others, each time with the name it has. */
    private void assertListed(Product product, Category... categories) {
        assertThat(namesInLists(product))
                .isEqualTo(Stream.of(categories)
                        .collect(Collectors.toMap(
                                JooqProductPageProjectorTests::idOf,
                                category -> product.content().name())));
    }

    private Map<UUID, String> namesInLists(Product product) {
        return dsl.selectFrom(CATEGORY_PRODUCTS)
                .where(CATEGORY_PRODUCTS.PRODUCT_ID.eq(product.id().value()))
                .fetchMap(CATEGORY_PRODUCTS.CATEGORY_ID, CATEGORY_PRODUCTS.NAME);
    }

    /** Where PostgreSQL keeps the rows of the page and the lists: elsewhere after each write, even of the same values. */
    private List<String> placesOfRows(Product product) {
        return dsl.fetch(
                        "select 'page' || ctid from catalog.product_page_view where product_id = ?"
                                + " union all (select category_id::text || ctid from catalog.category_products"
                                + " where product_id = ? order by category_id)",
                        product.id().value(),
                        product.id().value())
                .getValues(0, String.class);
    }

    private static UUID idOf(Category category) {
        return category.id().value();
    }

    private static String slugOf(Product product) {
        return product.content().slug();
    }

    private static CategoryView crumb(Category category, String name, String slug) {
        return new CategoryView(category.id().value(), name, slug);
    }

    /** The page with all products is as before. */
    private static Change change(Product product, Set<String> slugs, Set<Category> categories) {
        return change(product, slugs, categories, false);
    }

    /** The page with all products is different too. */
    private static Change listed(Product product, Set<String> slugs, Set<Category> categories) {
        return change(product, slugs, categories, true);
    }

    private static Change change(Product product, Set<String> slugs, Set<Category> categories, boolean listed) {
        return new Change(product.id().value(), slugs, pagesOf(categories), listed);
    }

    private static Set<CategoryPage> pagesOf(Set<Category> categories) {
        return categories.stream()
                .map(category ->
                        new CategoryPage(idOf(category), category.content().slug()))
                .collect(Collectors.toSet());
    }
}
