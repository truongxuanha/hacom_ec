package vn.oks.catalog.adapter.out.persistence;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.DynamicTest.dynamicTest;
import static vn.oks.catalog.ContentBuilder.content;
import static vn.oks.catalog.ContentBuilder.like;
import static vn.oks.jooq.catalog.Tables.CATEGORY_PRODUCTS;
import static vn.oks.jooq.catalog.Tables.PRODUCTS;
import static vn.oks.jooq.catalog.Tables.PRODUCT_PAGE_VIEW;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import org.jooq.DSLContext;
import org.jooq.JSONB;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.security.authentication.TestingAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import vn.oks.catalog.CatalogStorageTest;
import vn.oks.catalog.CatalogTestData;
import vn.oks.catalog.PageTestPictures;
import vn.oks.catalog.application.ProductPageView;
import vn.oks.catalog.application.ProductPageView.BrandView;
import vn.oks.catalog.application.ProductPageView.ImageView;
import vn.oks.catalog.application.command.ProductEdit;
import vn.oks.catalog.application.command.UpdateProduct;
import vn.oks.catalog.application.port.out.ProductPageProjector;
import vn.oks.catalog.application.port.out.ProductPages;
import vn.oks.catalog.application.port.out.ProductRepository;
import vn.oks.catalog.application.port.out.TaxonomyRepository;
import vn.oks.catalog.domain.Brand;
import vn.oks.catalog.domain.BrandId;
import vn.oks.catalog.domain.Category;
import vn.oks.catalog.domain.HttpsUrl;
import vn.oks.catalog.domain.MediaItem;
import vn.oks.catalog.domain.Product;
import vn.oks.catalog.domain.ProductContent;
import vn.oks.catalog.domain.ProductId;
import vn.oks.media.PictureLibrary;

/**
 * A page is made from rows that different transactions change. Whichever of two commits last, the page must show what both
 * have stored: nobody would rebuild it afterwards.
 */
@CatalogStorageTest
class ConcurrentPageRebuildTests {

    @Autowired
    private ProductRepository products;

    @Autowired
    private TaxonomyRepository taxonomy;

    @Autowired
    private ProductPageProjector projector;

    @Autowired
    private ProductPages pages;

    @Autowired
    private UpdateProduct updateProduct;

    @Autowired
    private CatalogTestData data;

    @Autowired
    private PageTestPictures pictures;

    @Autowired
    private PictureLibrary library;

    @Autowired
    private DSLContext dsl;

    @Autowired
    private PlatformTransactionManager transactions;

    private TransactionTemplate tx;
    private Brand brand;
    private Product product;

    @BeforeEach
    void aProductWithABrand() {
        tx = new TransactionTemplate(transactions);
        brand = Brand.create(BrandId.newId(), null, "Old brand");
        product = Product.create(
                ProductId.newId(), null, content().name("Old name").brand(brand).build());
        tx.executeWithoutResult(status -> {
            taxonomy.insert(brand);
            products.insert(product);
            data.rebuild(product);
        });
    }

    @Test
    void aProductEditedWhileItsBrandIsRenamedHasBoth() throws Exception {
        whileUncommitted(this::renameBrand, this::renameProduct);

        assertBothAreOn(page(product));
    }

    @Test
    void aBrandRenamedWhileItsProductIsEditedIsOnThePageWithTheEdit() throws Exception {
        whileUncommitted(this::renameProduct, this::renameBrand);

        assertBothAreOn(page(product));
    }

    /** The rename cannot see the new product yet, so the product has to wait for the new name. */
    @Test
    void aProductAddedWhileItsBrandIsRenamedHasTheNewName() throws Exception {
        String slug = CatalogTestData.unique("added");

        whileUncommitted(
                this::renameBrand, () -> data.shown(content().slug(slug).brand(brand)));

        assertThat(pages.findBySlug(slug).orElseThrow().content().brand())
                .isEqualTo(new BrandView(brand.id().value(), "New brand"));
    }

    /** A rebuild that is not part of an edit, as after a change to the format of the pages. */
    @Test
    void aRebuildDoesNotPutBackWhatAnEditReplaces() throws Exception {
        tx.executeWithoutResult(status -> dsl.update(PRODUCT_PAGE_VIEW)
                .set(PRODUCT_PAGE_VIEW.CARD, JSONB.valueOf("{}"))
                .where(PRODUCT_PAGE_VIEW.PRODUCT_ID.eq(product.id().value()))
                .execute());

        whileUncommitted(this::renameProduct, () -> data.rebuild(product));

        assertThat(page(product).name()).isEqualTo("New name");
    }

    /**
     * What an import does: categories, then products. The new category holds on to its parent through the foreign key, so
     * whoever changes the parent has to wait before it keeps the products waiting.
     */
    @Test
    void aCategoryAndAProductAreAddedWhileTheParentGetsAnotherSlug() throws Exception {
        Category parent = tx.execute(status -> data.category("Parent", null));
        assertThat(parent).isNotNull();
        String slug = CatalogTestData.unique("renamed");
        String added = CatalogTestData.unique("added");

        whileUncommitted(
                () -> data.category("Child", parent),
                () -> data.change(parent, new Category.Content("Parent", slug, null, 0, null, null)),
                () -> data.shown(content().slug(added).primary(parent)));

        assertThat(data.storedCategory(parent).content().slug()).isEqualTo(slug);
        assertThat(pages.findBySlug(added)).isPresent();
    }

    /** Neither could put the product into the right lists alone: one does not see the move, the other not the product. */
    @Test
    void aProductPutIntoACategoryThatIsMovedIsListedWhereItIsNow() throws Exception {
        Moving first = tx.execute(status -> new Moving(data));
        whileUncommitted(() -> move(first), () -> putInto(first));
        assertThat(listsOf(product)).containsExactlyInAnyOrderElementsOf(first.listsAfterwards());

        tx.executeWithoutResult(
                status -> data.edit(product, like(product.content()).categories()));
        Moving second = tx.execute(status -> new Moving(data));
        whileUncommitted(() -> putInto(second), () -> move(second));
        assertThat(listsOf(product)).containsExactlyInAnyOrderElementsOf(second.listsAfterwards());
    }

    /** A category that is on its way from one parent to another. */
    private record Moving(Category from, Category to, Category moved) {

        Moving(CatalogTestData data) {
            this(data.category("From", null), data);
        }

        private Moving(Category from, CatalogTestData data) {
            this(from, data.category("To", null), data.category("Moved", from));
        }

        List<UUID> listsAfterwards() {
            return List.of(moved.id().value(), to.id().value());
        }
    }

    private void move(Moving moving) {
        Category moved = moving.moved();
        data.change(
                moved,
                new Category.Content(
                        "Moved", moved.content().slug(), moving.to().id(), 0, null, null));
        projector.rebuildOfCategories(List.of(moved.id()));
    }

    private void putInto(Moving moving) {
        data.edit(product, like(product.content()).categories(moving.moved().id()));
    }

    private List<UUID> listsOf(Product listed) {
        return dsl.select(CATEGORY_PRODUCTS.CATEGORY_ID)
                .from(CATEGORY_PRODUCTS)
                .where(CATEGORY_PRODUCTS.PRODUCT_ID.eq(listed.id().value()))
                .fetch(CATEGORY_PRODUCTS.CATEGORY_ID);
    }

    /** The second is told that the brand is there already; neither ends in a deadlock. */
    @Test
    void twoImportsAddTheSameBrandsInAnotherOrder() {
        String one = CatalogTestData.unique("one");
        String two = CatalogTestData.unique("two");

        assertThatThrownBy(() -> whileUncommitted(
                        () -> addBrand(one),
                        () -> {
                            addBrand(two);
                            addBrand(one);
                        },
                        () -> addBrand(two)))
                .isInstanceOf(ExecutionException.class)
                .hasCauseInstanceOf(DuplicateKeyException.class);

        assertThat(taxonomy.findBrandsBySourceIds(List.of(one, two))).hasSize(2);
    }

    /** The announcement finds the page by its pictures, so it must not come before the page is stored. */
    @Test
    void aPictureBecomesReadyWhileAPageIsBuiltWithoutIt() throws Exception {
        String url = address();
        Product shown = shownWith(address());
        tx.executeWithoutResult(status -> library.pictures(List.of(url)));

        whileUncommitted(() -> showWith(shown, url), () -> pictures.finish(url, '1'));
        assertThat(page(shown).media().getFirst().variants()).isEmpty();
        pictures.announce();

        assertThat(page(shown).media().getFirst().fallbackUrl()).isEqualTo(PageTestPictures.fallbackUrl('1'));
    }

    @Test
    void aPageIsBuiltWhileItsPictureBecomesReady() throws Exception {
        String url = address();
        Product shown = shownWith(address());
        tx.executeWithoutResult(status -> library.pictures(List.of(url)));

        whileUncommitted(() -> pictures.finish(url, '1'), () -> showWith(shown, url));

        assertThat(page(shown).media().getFirst().fallbackUrl()).isEqualTo(PageTestPictures.fallbackUrl('1'));
    }

    /** It is found by the picture it had, and has to come out as the edit leaves it. */
    @Test
    void theEditStaysWhenItsFormerPictureIsAnnounced() throws Exception {
        String former = address();
        String wanted = address();
        Product shown = shownWith(former);
        pictures.finish(former, '1');

        whileUncommitted(() -> showWith(shown, wanted), () -> projector.rebuildUsing(List.of(former)));

        assertThat(page(shown).media()).extracting(ImageView::url).containsExactly(wanted);
        assertThat(pictures.of(shown)).containsExactly(wanted);
    }

    /**
     * More products than are worked on at a time, in two rebuilds that have none in common but the same new pictures, the
     * other way round: whoever recorded the pictures of its first products before those of all could wait for the other
     * forever.
     */
    @Test
    void twoLargeRebuildsRecordTheSameNewPictures() throws Exception {
        String first = address();
        String last = address();
        List<Product> one = products(first, last);
        List<Product> two = products(last, first);

        for (int round = 0; round < 5; round++) {
            pictures.forget(first, last);
            atOnce(() -> rebuild(one), () -> rebuild(two));
            assertThat(pictures.recorded(first, last)).isEqualTo(2);
        }
    }

    /**
     * The announcement needs the last of the products only, which has a picture nobody has recorded yet. The first products
     * have it too: a rebuild that recorded it before it had the last product as well would wait for the announcement, and the
     * announcement for the picture. A product in the middle is held to stop the rebuild just there.
     */
    @Test
    void picturesAreAnnouncedInTheMiddleOfALargeRebuild() throws Exception {
        String ready = address();
        String unknown = address();
        List<Product> all = new ArrayList<>(products(unknown, unknown));
        Product last = shownWith(ready, unknown);
        all.add(last);
        pictures.finish(ready, '1');
        pictures.forget(unknown);
        AtomicInteger announcing = new AtomicInteger();

        List<CompletableFuture<Void>> others = tx.execute(status -> {
            dsl.selectFrom(PRODUCTS)
                    .where(PRODUCTS.ID.eq(all.get(150).id().value()))
                    .forUpdate()
                    .execute();
            int session = session();
            CompletableFuture<Void> rebuild = CompletableFuture.runAsync(() -> rebuild(all));
            await().atMost(Duration.ofSeconds(10)).until(() -> isWaitedFor(session));
            CompletableFuture<Void> announcement = CompletableFuture.runAsync(() -> tx.executeWithoutResult(inner -> {
                announcing.set(session());
                projector.rebuildUsing(List.of(ready));
            }));
            await().atMost(Duration.ofSeconds(10)).until(() -> announcement.isDone() || isWaiting(announcing.get()));
            return List.of(rebuild, announcement);
        });

        assertThat(others).isNotNull();
        for (CompletableFuture<Void> other : others) {
            other.get(10, TimeUnit.SECONDS);
        }
        assertThat(page(last).media().getFirst().fallbackUrl()).isEqualTo(PageTestPictures.fallbackUrl('1'));
    }

    /** As a migration does that changes these tables: whoever has read one of them would never get the lock. */
    @TestFactory
    Stream<DynamicTest> nothingIsReadBeforeTheLockOnBrandsAndCategories() {
        String url = address();
        Category category = tx.execute(status -> data.category("Category", null));
        assertThat(category).isNotNull();
        Product shown = shownWith(url);
        Map<String, Runnable> rebuilds = Map.of(
                "of products", () -> data.rebuild(shown),
                "of brands", () -> projector.rebuildOfBrands(List.of(brand.id())),
                "of categories", () -> projector.rebuildOfCategories(List.of(category.id())),
                "of pictures", () -> projector.rebuildUsing(List.of(url)),
                "of a product that is edited", () -> editAsAnEditor(shown));
        return rebuilds.entrySet().stream()
                .map(rebuild -> dynamicTest(
                        rebuild.getKey(),
                        () -> whileUncommitted(
                                () -> TaxonomyLock.forTaxonomyChange(dsl),
                                rebuild.getValue(),
                                () -> dsl.execute("lock table catalog.products, catalog.categories,"
                                        + " catalog.product_page_view, catalog.product_pictures,"
                                        + " catalog.product_categories, catalog.category_products"
                                        + " in access exclusive mode"))));
    }

    /** Through the use case, which reads the product itself before it has the page rebuilt. */
    private void editAsAnEditor(Product edited) {
        SecurityContextHolder.getContext()
                .setAuthentication(
                        new TestingAuthenticationToken(UUID.randomUUID().toString(), "n/a", "catalog:write"));
        try {
            updateProduct.execute(edited.id(), edited.version(), withName(edited.content(), "Edited"));
        } finally {
            SecurityContextHolder.clearContext();
        }
    }

    private static ProductEdit withName(ProductContent content, String name) {
        return new ProductEdit(
                name,
                content.slug(),
                content.status(),
                content.brandId(),
                content.primaryCategoryId(),
                content.categoryIds(),
                content.summary(),
                content.descriptionHtml(),
                content.specifications(),
                content.variants().stream()
                        .map(variant -> new ProductEdit.VariantEdit(
                                variant.id(), variant.name(), variant.sku(), variant.price(), variant.priceVisible()))
                        .toList(),
                content.media(),
                content.documents(),
                content.seoTitle(),
                content.seoDescription());
    }

    /** More than are worked on at a time: the first half has one picture and the second half the other. */
    private List<Product> products(String ofFirst, String ofSecond) {
        List<Product> made = tx.execute(status -> IntStream.range(0, 202)
                .mapToObj(i -> data.product(content().media(picture(i < 101 ? ofFirst : ofSecond))))
                .toList());
        assertThat(made).isNotNull();
        return made;
    }

    private Product shownWith(String... urls) {
        Product shown = tx.execute(status -> data.shown(content()
                .media(Stream.of(urls).map(ConcurrentPageRebuildTests::picture).toArray(MediaItem[]::new))));
        assertThat(shown).isNotNull();
        return shown;
    }

    private void showWith(Product shown, String url) {
        data.edit(shown, like(shown.content()).media(picture(url)));
    }

    private void rebuild(List<Product> all) {
        tx.executeWithoutResult(status -> data.rebuild(all.toArray(Product[]::new)));
    }

    private static MediaItem picture(String url) {
        return new MediaItem(new HttpsUrl(url), null, null, null);
    }

    private static String address() {
        return "https://cdn.oks.vn/" + CatalogTestData.unique("picture") + ".jpg";
    }

    /** Fails when one of them does, as with a deadlock. */
    private static void atOnce(Runnable one, Runnable two) throws Exception {
        CyclicBarrier start = new CyclicBarrier(2);
        CompletableFuture.allOf(startTogether(start, one), startTogether(start, two))
                .get(60, TimeUnit.SECONDS);
    }

    private static CompletableFuture<Void> startTogether(CyclicBarrier start, Runnable work) {
        return CompletableFuture.runAsync(() -> {
            try {
                start.await(10, TimeUnit.SECONDS);
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
            work.run();
        });
    }

    private void addBrand(String sourceId) {
        taxonomy.insert(Brand.create(BrandId.newId(), sourceId, "Brand"));
    }

    private void renameBrand() {
        data.rename(brand, "New brand");
        projector.rebuildOfBrands(List.of(brand.id()));
    }

    private void renameProduct() {
        data.edit(product, like(product.content()).name("New name"));
    }

    private ProductPageView page(Product of) {
        return pages.findBySlug(of.content().slug()).orElseThrow().content();
    }

    private void assertBothAreOn(ProductPageView page) {
        assertThat(page.name()).isEqualTo("New name");
        assertThat(page.brand()).isEqualTo(new BrandView(brand.id().value(), "New brand"));
    }

    private void whileUncommitted(Runnable first, Runnable second) throws Exception {
        whileUncommitted(first, second, () -> {});
    }

    /**
     * Runs {@code second} in a transaction of another thread while the one of {@code first} is open. As soon as the other one
     * waits for this one, {@code rest} runs in the transaction of {@code first}, which then commits.
     */
    private void whileUncommitted(Runnable first, Runnable second, Runnable rest) throws Exception {
        CompletableFuture<Void> other = tx.execute(status -> {
            first.run();
            int session = session();
            CompletableFuture<Void> running =
                    CompletableFuture.runAsync(() -> tx.executeWithoutResult(inner -> second.run()));
            await().atMost(Duration.ofSeconds(10)).until(() -> running.isDone() || isWaitedFor(session));
            assertThat(running).isNotDone();
            rest.run();
            return running;
        });
        assertThat(other).isNotNull();
        other.get(10, TimeUnit.SECONDS);
    }

    private int session() {
        return dsl.fetchSingle("select pg_backend_pid()").get(0, Integer.class);
    }

    private boolean isWaiting(int session) {
        return dsl.fetchSingle("select cardinality(pg_blocking_pids(?)) > 0", session)
                .get(0, Boolean.class);
    }

    /** PostgreSQL itself says that another session is blocked by this one. */
    private boolean isWaitedFor(int session) {
        return dsl.fetchSingle(
                        "select exists(select 1 from pg_locks where not granted and ? = any(pg_blocking_pids(pid)))",
                        session)
                .get(0, Boolean.class);
    }
}
