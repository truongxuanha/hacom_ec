package vn.oks.catalog.adapter.out.persistence;

import static org.assertj.core.api.Assertions.assertThat;
import static vn.oks.catalog.ContentBuilder.content;
import static vn.oks.catalog.ContentBuilder.like;
import static vn.oks.jooq.catalog.Tables.PRODUCT_PAGE_VIEW;

import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import org.jooq.DSLContext;
import org.jooq.JSONB;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import vn.oks.catalog.CatalogStorageTest;
import vn.oks.catalog.CatalogTestData;
import vn.oks.catalog.application.ProductPageView;
import vn.oks.catalog.application.ProductPageView.BrandView;
import vn.oks.catalog.application.port.out.ProductPageProjector;
import vn.oks.catalog.application.port.out.ProductPages;
import vn.oks.catalog.application.port.out.ProductRepository;
import vn.oks.catalog.application.port.out.TaxonomyRepository;
import vn.oks.catalog.domain.Brand;
import vn.oks.catalog.domain.BrandId;
import vn.oks.catalog.domain.Product;
import vn.oks.catalog.domain.ProductId;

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
    private CatalogTestData data;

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

    /**
     * Runs {@code second} in a transaction of another thread while the one of {@code first} is open. Unless it waits by
     * itself it is given the time to do its work, on what it can see.
     */
    private void whileUncommitted(Runnable first, Runnable second) throws Exception {
        CompletableFuture<Void> other = tx.execute(status -> {
            first.run();
            CompletableFuture<Void> running =
                    CompletableFuture.runAsync(() -> tx.executeWithoutResult(inner -> second.run()));
            pause();
            return running;
        });
        assertThat(other).isNotNull();
        other.get(10, TimeUnit.SECONDS);
    }

    private static void pause() {
        try {
            Thread.sleep(500);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
    }
}
