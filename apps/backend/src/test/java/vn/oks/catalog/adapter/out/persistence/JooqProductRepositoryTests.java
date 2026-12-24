package vn.oks.catalog.adapter.out.persistence;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static vn.oks.catalog.CatalogTestData.unique;
import static vn.oks.catalog.ContentBuilder.content;
import static vn.oks.catalog.ContentBuilder.full;
import static vn.oks.catalog.ContentBuilder.like;
import static vn.oks.catalog.ContentBuilder.vnd;
import static vn.oks.jooq.catalog.Tables.PRODUCTS;
import static vn.oks.jooq.catalog.Tables.PRODUCT_CATEGORIES;
import static vn.oks.jooq.catalog.Tables.PRODUCT_DOCUMENTS;
import static vn.oks.jooq.catalog.Tables.PRODUCT_MEDIA;
import static vn.oks.jooq.catalog.Tables.PRODUCT_VARIANTS;

import java.util.List;
import java.util.UUID;
import org.jooq.DSLContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.security.authentication.TestingAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.context.transaction.TestTransaction;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.annotation.Transactional;
import vn.oks.catalog.CatalogStorageTest;
import vn.oks.catalog.CatalogTestData;
import vn.oks.catalog.application.port.out.ProductRepository;
import vn.oks.catalog.domain.Brand;
import vn.oks.catalog.domain.Category;
import vn.oks.catalog.domain.Document;
import vn.oks.catalog.domain.HttpsUrl;
import vn.oks.catalog.domain.MediaItem;
import vn.oks.catalog.domain.Product;
import vn.oks.catalog.domain.ProductId;
import vn.oks.catalog.domain.Specification;
import vn.oks.catalog.domain.Variant;
import vn.oks.catalog.domain.VariantId;
import vn.oks.shared.error.DomainException;
import vn.oks.shared.error.PlatformErrorCode;

@CatalogStorageTest
@Transactional
class JooqProductRepositoryTests {

    @Autowired
    private ProductRepository products;

    @Autowired
    private CatalogTestData data;

    @Autowired
    private DSLContext dsl;

    private Brand brand;
    private Category plc;
    private Category automation;

    @BeforeEach
    void taxonomy() {
        brand = data.brand("Siemens");
        automation = data.category("Tự động hóa", null);
        plc = data.category("PLC", automation);
    }

    @AfterEach
    void signOut() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void readsBackEveryField() {
        String sourceId = unique("source");
        Product product = Product.create(
                ProductId.newId(), sourceId, full(brand, plc, automation).build());

        products.insert(product);

        assertThat(products.findById(product.id())).get().satisfies(stored -> assertSame(stored, product));
        assertThat(products.findBySourceIds(List.of(sourceId, unique("other"))))
                .singleElement()
                .satisfies(stored -> assertSame(stored, product));
    }

    @Test
    void readsBackAProductWithNothingOptional() {
        Product product = data.product(content());

        assertThat(products.findById(product.id())).get().satisfies(stored -> assertSame(stored, product));
    }

    @Test
    void findsNothingByAnUnknownId() {
        assertThat(products.findById(ProductId.newId())).isEmpty();
        assertThat(products.findBySourceIds(List.of(unique("source")))).isEmpty();
        assertThat(products.findBySourceIds(List.of())).isEmpty();
    }

    /** With one product in the tables, a query that forgot whose children it reads would still be right. */
    @Test
    void everyProductHasItsOwnChildren() {
        Product one = Product.create(
                ProductId.newId(), unique("a"), full(brand, plc, automation).build());
        Product other = Product.create(
                ProductId.newId(), unique("b"), full(brand, automation, plc).build());
        products.insert(one);
        products.insert(other);

        assertThat(products.findBySourceIds(List.of(one.sourceId(), other.sourceId())))
                .extracting(Product::content)
                .containsExactlyInAnyOrder(one.content(), other.content());
    }

    @Test
    void updateAddsChangesAndRemovesChildren() {
        Product product = data.product(full(brand, plc, automation));
        Variant kept = product.content().variants().get(1);
        Variant changed = new Variant(kept.id(), "CPU 226 XP", kept.sku(), vnd("42"), true, kept.sourceId());
        Variant added = new Variant(VariantId.newId(), "CPU 228", null, null, true, null);
        MediaItem picture = product.content().media().get(1);

        // The first variant and picture are gone, the second ones have moved to the front, and one is new.
        Product edited = products.findById(product.id()).orElseThrow();
        edited.edit(like(product.content())
                .name("PLC S7-300")
                .brand(null)
                .primary(automation)
                .categories(automation.id())
                .specifications(new Specification("Nguồn", "24 V"))
                .variants(changed, added)
                .media(picture)
                .documents(
                        new Document("Hướng dẫn", new HttpsUrl("https://cdn.oks.vn/manual.pdf")),
                        product.content().documents().getFirst())
                .seo(null, null)
                .build());
        products.update(edited);

        Product stored = products.findById(product.id()).orElseThrow();
        assertThat(stored.content()).isEqualTo(edited.content());
        assertThat(stored.version()).isEqualTo(1);
        // Straight from the tables: what the reading does not show must not be left behind either.
        UUID id = product.id().value();
        assertThat(dsl.fetchCount(PRODUCT_VARIANTS, PRODUCT_VARIANTS.PRODUCT_ID.eq(id)))
                .isEqualTo(2);
        assertThat(dsl.fetchCount(PRODUCT_MEDIA, PRODUCT_MEDIA.PRODUCT_ID.eq(id)))
                .isEqualTo(1);
        assertThat(dsl.fetchCount(PRODUCT_DOCUMENTS, PRODUCT_DOCUMENTS.PRODUCT_ID.eq(id)))
                .isEqualTo(2);
        assertThat(dsl.fetchCount(PRODUCT_CATEGORIES, PRODUCT_CATEGORIES.PRODUCT_ID.eq(id)))
                .isEqualTo(1);
    }

    @Test
    void updateLeavesOtherProductsAlone() {
        Product product = data.product(full(brand, plc, automation));
        Product other = data.product(full(brand, plc, automation));

        data.edit(product, content());

        assertThat(products.findById(other.id())).get().satisfies(stored -> assertSame(stored, other));
    }

    @Test
    void aStaleUpdateIsRefusedAndChangesNothing() {
        Product product = data.product(full(brand, plc, automation));
        Product first = products.findById(product.id()).orElseThrow();
        Product second = products.findById(product.id()).orElseThrow();
        first.edit(like(product.content()).name("First").build());
        products.update(first);

        second.edit(content().name("Second").build());

        assertThatThrownBy(() -> products.update(second))
                .isInstanceOfSatisfying(
                        DomainException.class,
                        refused -> assertThat(refused.errorCode()).isEqualTo(PlatformErrorCode.PRECONDITION_FAILED));
        assertThat(products.findById(product.id()).orElseThrow().content()).isEqualTo(first.content());
    }

    /** Baskets refer to the id of a variant, so it must not end up under another product. */
    @Test
    void aVariantOfAnotherProductCannotBeTaken() {
        Product product = data.product(full(brand, plc, automation));
        Variant taken = product.content().variants().getFirst();

        assertThatThrownBy(() -> data.product(content().variants(taken))).isInstanceOf(DuplicateKeyException.class);
    }

    @Test
    void remembersWhoCreatedAndWhoLastChangedAProduct() {
        UUID creator = UUID.randomUUID();
        UUID editor = UUID.randomUUID();
        signInAs(creator);
        Product product = data.product(content());
        signInAs(editor);
        data.edit(product, content());

        var row = dsl.selectFrom(PRODUCTS)
                .where(PRODUCTS.ID.eq(product.id().value()))
                .fetchSingle();
        assertThat(row.getCreatedBy()).isEqualTo(creator);
        assertThat(row.getUpdatedBy()).isEqualTo(editor);
        assertThat(row.getUpdatedAt()).isAfter(row.getCreatedAt());
    }

    @Test
    void writesNeedTheCallersTransaction() {
        TestTransaction.end();
        Product product = Product.create(ProductId.newId(), null, content().build());

        assertThatThrownBy(() -> products.insert(product)).isInstanceOf(IllegalTransactionStateException.class);
        assertThatThrownBy(() -> products.update(product)).isInstanceOf(IllegalTransactionStateException.class);
    }

    private static void assertSame(Product stored, Product expected) {
        assertThat(stored.id()).isEqualTo(expected.id());
        assertThat(stored.sourceId()).isEqualTo(expected.sourceId());
        assertThat(stored.content()).isEqualTo(expected.content());
        assertThat(stored.version()).isEqualTo(expected.version());
    }

    private static void signInAs(UUID userId) {
        SecurityContextHolder.getContext()
                .setAuthentication(new TestingAuthenticationToken(userId.toString(), "n/a", "ROLE_ADMINISTRATOR"));
    }
}
