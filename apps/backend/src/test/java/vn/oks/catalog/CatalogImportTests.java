package vn.oks.catalog;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;
import static org.awaitility.Awaitility.await;
import static vn.oks.catalog.CatalogTestData.unique;
import static vn.oks.catalog.ContentBuilder.content;
import static vn.oks.catalog.ContentBuilder.vnd;
import static vn.oks.catalog.ImportRecords.brand;
import static vn.oks.catalog.ImportRecords.categories;
import static vn.oks.catalog.ImportRecords.category;
import static vn.oks.catalog.ImportRecords.product;
import static vn.oks.catalog.ImportRecords.products;
import static vn.oks.catalog.ImportRecords.with;
import static vn.oks.jooq.catalog.Tables.CATEGORY_PRODUCTS;
import static vn.oks.jooq.identity.Tables.AUDIT_LOG;
import static vn.oks.jooq.routing.Tables.SLUGS;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.jooq.DSLContext;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestComponent;
import org.springframework.context.annotation.Import;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.node.ObjectNode;
import vn.oks.catalog.CatalogBatch.ProductRecord;
import vn.oks.catalog.CatalogImport.ImportResult;
import vn.oks.catalog.CatalogImport.Rejected;
import vn.oks.catalog.CatalogImport.Warning;
import vn.oks.catalog.application.ProductPage;
import vn.oks.catalog.application.ProductPageView.CategoryView;
import vn.oks.catalog.application.port.out.ProductPages;
import vn.oks.catalog.application.port.out.ProductRepository;
import vn.oks.catalog.application.port.out.TaxonomyRepository;
import vn.oks.catalog.domain.Category;
import vn.oks.catalog.domain.Product;
import vn.oks.catalog.domain.ProductStatus;
import vn.oks.catalog.domain.Variant;
import vn.oks.catalog.events.CategoriesChanged;
import vn.oks.catalog.events.ProductsChanged;
import vn.oks.catalog.events.ProductsChanged.CategoryPage;
import vn.oks.catalog.events.ProductsChanged.Change;
import vn.oks.routing.RouteLookup;
import vn.oks.testsupport.FixtureTables;

@CatalogStorageTest
@Import(CatalogImportTests.Events.class)
class CatalogImportTests {

    /** Hears what is published in a transaction that is about to commit, and can still make it fail. */
    @TestComponent
    static class Events {

        final List<ProductsChanged> heard = new ArrayList<>();
        final List<CategoriesChanged> heardOfCategories = new ArrayList<>();
        final AtomicReference<@Nullable Runnable> action = new AtomicReference<>();

        @TransactionalEventListener(phase = TransactionPhase.BEFORE_COMMIT)
        void on(ProductsChanged event) {
            heard.add(event);
            Runnable next = action.get();
            if (next != null) {
                next.run();
            }
        }

        @TransactionalEventListener(phase = TransactionPhase.BEFORE_COMMIT)
        void on(CategoriesChanged event) {
            heardOfCategories.add(event);
        }
    }

    @Autowired
    private CatalogImport catalog;

    @Autowired
    private ProductRepository products;

    @Autowired
    private TaxonomyRepository taxonomy;

    @Autowired
    private ProductPages pages;

    @Autowired
    private RouteLookup routes;

    @Autowired
    private CatalogTestData data;

    @Autowired
    private DSLContext dsl;

    @Autowired
    private PlatformTransactionManager transactions;

    @Autowired
    private Events events;

    private String id;
    private String other;

    @BeforeEach
    void newSourceIds() {
        id = unique("p");
        other = unique("other");
        events.heard.clear();
        events.heardOfCategories.clear();
        events.action.set(null);
    }

    @Test
    void newRecordsAreStoredWithTheirAddressAndTheirPage() {
        String maker = unique("maker");
        String parent = unique("parent");
        String child = unique("child");
        ProductRecord full = product(
                id,
                with("brandSourceId", "'" + maker + "'")
                        .andThen(with("primaryCategorySourceId", "'" + child + "'"))
                        .andThen(with("categorySourceIds", "['" + parent + "']"))
                        .andThen(with("summary", "'Hai\\ndòng'"))
                        .andThen(with("descriptionHtml", "'<h1 class=x>Mô tả</h1><script>x</script>'"))
                        .andThen(with("specifications", "[{'label':'Điện áp','value':'220 V'}]"))
                        .andThen(with(
                                "variants",
                                "[{'sourceId':'v1','name':'Nhỏ','sku':'S-1','priceVisible':true,"
                                        + "'price':{'amount':'1250000.5','currency':'VND'}},"
                                        + "{'sourceId':'v2','name':'Lớn','priceVisible':false}]"))
                        .andThen(with("media", "[{'url':'https://cdn.oks.vn/a.jpg','alt':'Mặt','width':8,'height':6}]"))
                        .andThen(with("documents", "[{'name':'Catalogue','url':'https://cdn.oks.vn/a.pdf'}]"))
                        .andThen(with("seoTitle", "'Title'"))
                        .andThen(with("seoDescription", "'Text'")));

        // The child comes before its parent.
        ImportResult result = catalog.apply(new CatalogBatch(
                List.of(brand(maker, "OKS")),
                List.of(
                        category(
                                child,
                                with("parentSourceId", "'" + parent + "'").andThen(with("name", "'Con'"))),
                        category(parent, with("name", "'Cha'"))),
                List.of(full, product(other))));

        assertThat(result).isEqualTo(new ImportResult(5, 0, 0, List.of(), List.of()));
        Product stored = stored(id);
        ProductPage page = pages.findBySlug(id).orElseThrow();
        assertThat(page.content().brand()).extracting("name").isEqualTo("OKS");
        assertThat(page.content().breadcrumb()).extracting(CategoryView::name).containsExactly("Cha", "Con");
        assertThat(stored.content().categoryIds())
                .containsExactlyInAnyOrder(
                        storedCategory(parent).id(), storedCategory(child).id());
        assertThat(stored.content().summary()).isEqualTo("Hai\ndòng");
        assertThat(stored.content().descriptionHtml()).isEqualTo("<h2>Mô tả</h2>");
        assertThat(stored.content().specifications()).extracting("value").containsExactly("220 V");
        assertThat(stored.content().variants())
                .extracting(Variant::sourceId, Variant::name, Variant::sku, Variant::price, Variant::priceVisible)
                .containsExactly(
                        tuple("v1", "Nhỏ", "S-1", vnd("1250000.50"), true), tuple("v2", "Lớn", null, null, false));
        assertThat(stored.content().media()).extracting("alt", "width").containsExactly(tuple("Mặt", 8));
        assertThat(stored.content().documents()).extracting("name").containsExactly("Catalogue");
        assertThat(stored.content().seoTitle()).isEqualTo("Title");
        assertThat(stored.content().seoDescription()).isEqualTo("Text");
        assertThat(routes.find(id).orElseThrow().entity().id())
                .isEqualTo(stored.id().value());
        assertThat(routes.find(child).orElseThrow().entity().id())
                .isEqualTo(storedCategory(child).id().value());
    }

    @Test
    void aBatchPublishesOneEventForAllItsProducts() {
        catalog.apply(products(product(id), product(other), product(unique("draft"), with("status", "'DRAFT'"))));

        assertThat(events.heard).hasSize(1);
        assertThat(events.heard.getFirst().changes())
                .extracting(Change::productId)
                .containsExactlyInAnyOrder(
                        stored(id).id().value(), stored(other).id().value());
    }

    @Test
    void theSameBatchAgainChangesNothing() {
        String group = unique("group");
        CatalogBatch batch = new CatalogBatch(
                List.of(brand(group, "OKS")),
                List.of(category(
                        group,
                        with("name", "'Nhóm  '")
                                .andThen(with("seoTitle", "' Nhóm | OKS '"))
                                .andThen(with("seoDescription", "' '")))),
                List.of(
                        product(
                                id,
                                with("brandSourceId", "'" + group + "'")
                                        .andThen(with("primaryCategorySourceId", "'" + group + "'"))
                                        .andThen(with("descriptionHtml", "'<div>a</div><b>b</b>'"))
                                        .andThen(with(
                                                "variants",
                                                "[{'priceVisible':true,'price':{'amount':'5','currency':'VND'}}]"))),
                        product(
                                other,
                                with("status", "'DRAFT'")
                                        .andThen(with(
                                                "descriptionHtml",
                                                "'<p><img src=https://cdn.oks.vn/" + other + ".jpg></p>'")))));
        catalog.apply(batch);
        Product before = stored(id);
        List<String> recorded = pictureRows();
        assertThat(recorded).hasSize(1);
        long revision = pages.findBySlug(id).orElseThrow().revision();
        events.heard.clear();
        events.heardOfCategories.clear();

        ImportResult again = catalog.apply(batch);

        assertThat(again).isEqualTo(new ImportResult(0, 0, 4, List.of(), List.of()));
        assertThat(stored(id).version()).isEqualTo(before.version());
        assertThat(stored(id).content()).isEqualTo(before.content());
        assertThat(pages.findBySlug(id).orElseThrow().revision()).isEqualTo(revision);
        assertThat(pictureRows()).isEqualTo(recorded);
        // Work that follows a change, such as a refresh job, starts with the event.
        assertThat(events.heard).isEmpty();
        assertThat(events.heardOfCategories).isEmpty();
        assertThat(auditEntries(before)).isZero();
    }

    /** Of the draft, with the transaction that has written them. */
    private List<String> pictureRows() {
        return dsl.fetch(
                        "select xmin || ' ' || url from catalog.product_pictures where product_id = ? order by url",
                        stored(other).id().value())
                .getValues(0, String.class);
    }

    @Test
    void aProductThatIsDifferentIsUpdatedAndKeepsItsIds() {
        String variants =
                "[{'sourceId':'a','name':'A','priceVisible':true},{'sourceId':'b','name':'B','priceVisible':true}]";
        catalog.apply(products(product(id, with("variants", variants)), product(other)));
        Product before = stored(id);
        events.heard.clear();

        ImportResult result = catalog.apply(products(
                product(
                        id,
                        with("name", "'Renamed'")
                                .andThen(with(
                                        "variants",
                                        "[{'sourceId':'c','name':'C','priceVisible':true},"
                                                + "{'sourceId':'b','name':'B2','priceVisible':true},"
                                                + "{'sourceId':'a','name':'A','priceVisible':true}]"))),
                product(other)));

        assertThat(result).isEqualTo(new ImportResult(0, 1, 1, List.of(), List.of()));
        Product after = stored(id);
        assertThat(after.id()).isEqualTo(before.id());
        assertThat(after.content().variants()).extracting(Variant::name).containsExactly("C", "B2", "A");
        assertThat(after.content().variants().get(1).id())
                .isEqualTo(before.content().variants().get(1).id());
        assertThat(after.content().variants().get(2).id())
                .isEqualTo(before.content().variants().get(0).id());
        assertThat(pages.findBySlug(id).orElseThrow().content().name()).isEqualTo("Renamed");
        assertThat(events.heard)
                .singleElement()
                .satisfies(event -> assertThat(event.changes())
                        .extracting(Change::productId)
                        .containsExactly(after.id().value()));
        // An editor whose changes are replaced can see by what.
        assertThat(auditEntries(after)).isEqualTo(1);
    }

    /** The two kinds of file for one product: with the id of the only variant, and without. */
    @ParameterizedTest
    @CsvSource(
            quoteCharacter = '`',
            value = {"null, 'v1', v1", "'v1', null, v1", "null, null, "})
    void theOnlyVariantStaysTheSameOne(String first, String second, @Nullable String storedSourceId) {
        catalog.apply(products(product(id, with("variants", "[{'sourceId':" + first + ",'priceVisible':true}]"))));
        Variant before = stored(id).content().variants().getFirst();

        catalog.apply(
                products(product(id, with("variants", "[{'sourceId':" + second + ",'sku':'S','priceVisible':true}]"))));

        Variant after = stored(id).content().variants().getFirst();
        assertThat(after.id()).isEqualTo(before.id());
        assertThat(after.sku()).isEqualTo("S");
        assertThat(after.sourceId()).isEqualTo(storedSourceId);
    }

    @Test
    void anotherVariantInPlaceOfTheOnlyOneIsNew() {
        catalog.apply(products(product(id, with("variants", "[{'sourceId':'v1','priceVisible':true}]"))));
        Variant before = stored(id).content().variants().getFirst();

        catalog.apply(products(product(id, with("variants", "[{'sourceId':'v2','priceVisible':true}]"))));

        assertThat(stored(id).content().variants().getFirst().id()).isNotEqualTo(before.id());
    }

    @Test
    void aPriceOfZeroIsNoPrice() {
        catalog.apply(products(
                product(id, with("variants", "[{'priceVisible':true,'price':{'amount':'0.00','currency':'VND'}}]"))));

        assertThat(stored(id).content().variants().getFirst().price()).isNull();
    }

    @Test
    void whatTheBatchDoesNotMentionStaysAsItIs() {
        catalog.apply(products(product(id), product(other)));
        Product before = stored(other);

        catalog.apply(products(product(id, with("name", "'Renamed'"))));

        assertThat(stored(other).version()).isEqualTo(before.version());
        assertThat(pages.findBySlug(other)).isPresent();
    }

    @ParameterizedTest
    @CsvSource(
            delimiter = '|',
            quoteCharacter = '`',
            value = {
                "sourceId        | null                                          | catalog.invalid-product",
                "sourceId        | ' '                                           | catalog.invalid-product",
                "name            | null                                          | catalog.invalid-product",
                "name            | ' '                                           | catalog.invalid-product",
                "name            | 'a\\u0000'                                     | catalog.invalid-product",
                "name            | 'a\\ud800'                                     | catalog.invalid-product",
                "slug            | null                                          | catalog.invalid-product",
                "slug            | 'Not A Slug'                                  | routing.invalid-slug",
                "slug            | 'admin'                                       | routing.invalid-slug",
                "status          | null                                          | catalog.invalid-product",
                "status          | 'ACTIVE'                                      | catalog.invalid-product",
                "brandSourceId   | 'nobody'                                      | catalog.unknown-brand",
                "primaryCategorySourceId | 'nowhere'                             | catalog.unknown-category",
                "categorySourceIds | ['nowhere']                                 | catalog.unknown-category",
                "variants        | []                                            | catalog.invalid-product",
                "variants        | [{'priceVisible':true},{'priceVisible':true}] | catalog.invalid-product",
                "variants        | [{'sourceId':'a','priceVisible':true},{'sourceId':'a','priceVisible':true}] | catalog.invalid-product",
                "variants        | [{'priceVisible':true,'price':{'amount':'-1','currency':'VND'}}]   | catalog.invalid-product",
                "variants        | [{'priceVisible':true,'price':{'amount':'1.234','currency':'VND'}}] | catalog.invalid-product",
                "variants        | [{'priceVisible':true,'price':{'amount':'x','currency':'VND'}}]    | catalog.invalid-product",
                "variants        | [{'priceVisible':true,'price':{'amount':'1','currency':'đồng'}}]   | catalog.invalid-product",
                "variants        | [{'priceVisible':true,'price':{'amount':'1'}}]                     | catalog.invalid-product",
                "variants        | [{'priceVisible':true,'price':{'currency':'VND'}}]                 | catalog.invalid-product",
                "media           | [{'url':'http://other.example/a.jpg'}]        | catalog.invalid-product",
                "media           | [{'alt':'No address'}]                        | catalog.invalid-product",
                "media           | [{'url':'https://cdn.oks.vn/\\ud800'}]         | catalog.invalid-product",
                "variants        | [{'sourceId':'\\u0000','priceVisible':true}]   | catalog.invalid-product",
                "variants        | [{'sourceId':'\\udc00','priceVisible':true}]   | catalog.invalid-product",
                "documents       | [{'name':'No address'}]                       | catalog.invalid-product",
                "documents       | [{'url':'https://cdn.oks.vn/a.pdf'}]          | catalog.invalid-product",
                "specifications  | [{'label':'No value'}]                        | catalog.invalid-product",
                "specifications  | [{'value':'No label'}]                        | catalog.invalid-product"
            })
    void aBadRecordIsReportedAndTheOthersAreStored(String member, String value, String code) {
        // On both sides of it, whichever order they are written in.
        String last = unique("last");

        ImportResult result = catalog.apply(products(product(other), product(id, with(member, value)), product(last)));

        assertThat(result.created()).isEqualTo(2);
        assertThat(result.rejected()).singleElement().satisfies(rejected -> {
            assertThat(rejected.code()).isEqualTo(code);
            assertThat(rejected.sourceId()).isEqualTo(member.equals("sourceId") ? "" : id);
            assertThat(rejected.detail()).isNotBlank();
        });
        assertThat(products.findBySourceIds(List.of(id))).isEmpty();
        assertThat(pages.findBySlug(other)).isPresent();
        assertThat(pages.findBySlug(last)).isPresent();
        assertThat(events.heard)
                .singleElement()
                .satisfies(event -> assertThat(event.changes()).hasSize(2));
    }

    @Test
    void anUnreadableDescriptionIsABadRecordLikeAnyOther() {
        String unreadable = "<b><div><p>".repeat(520) + "text";

        ImportResult result = catalog.apply(
                products(product(id, record -> record.put("descriptionHtml", unreadable)), product(other)));

        assertThat(result.created()).isEqualTo(1);
        assertThat(result.rejected()).extracting(Rejected::code).containsExactly("catalog.invalid-product");
    }

    @Test
    void aSlugOfAnotherPageIsRefusedAndTheOthersAreStored() {
        String taken = unique("taken");
        String group = unique("group");
        catalog.apply(new CatalogBatch(
                List.of(), List.of(category(group, record -> {})), List.of(product(taken), product(other))));

        ImportResult result = catalog.apply(products(
                product(id, with("slug", "'" + taken + "'")),
                // One that is stored already keeps the slug and the content it has.
                product(other, with("slug", "'" + group + "'").andThen(with("name", "'Renamed'"))),
                product(unique("fine"))));

        assertThat(result.created()).isEqualTo(1);
        assertThat(result.rejected())
                .extracting(Rejected::sourceId, Rejected::code)
                .containsExactlyInAnyOrder(tuple(id, "routing.slug-taken"), tuple(other, "routing.slug-taken"));
        assertThat(products.findBySourceIds(List.of(id))).isEmpty();
        assertThat(pages.findBySlug(other).orElseThrow().content().name()).isEqualTo("Passbox");
        assertThat(routes.find(group).orElseThrow().entity().id())
                .isEqualTo(storedCategory(group).id().value());
    }

    @Test
    void ofNewProductsWithOneSlugTheFirstOfTheFileGetsIt() {
        String slug = unique("slug");
        List<String> ids = Stream.generate(() -> unique("p")).limit(12).toList();

        ImportResult result = catalog.apply(new CatalogBatch(
                List.of(),
                List.of(),
                ids.stream()
                        .map(one -> product(one, with("slug", "'" + slug + "'")))
                        .toList()));

        assertThat(result.rejected()).extracting(Rejected::sourceId).containsExactlyElementsOf(ids.subList(1, 12));
        assertThat(stored(ids.getFirst()).content().slug()).isEqualTo(slug);
    }

    @Test
    void theSecondRecordWithOneSourceIdIsRefused() {
        String group = unique("group");

        ImportResult result = catalog.apply(new CatalogBatch(
                List.of(brand(group, "First"), brand(group, "Second")),
                List.of(category(group, record -> {}), category(group, with("name", "'Second'"))),
                List.of(product(id), product(id, with("name", "'Second'")))));

        assertThat(result.created()).isEqualTo(3);
        assertThat(result.rejected())
                .extracting(Rejected::code)
                .containsExactly("catalog.invalid-brand", "catalog.invalid-category", "catalog.invalid-product");
        assertThat(stored(id).content().name()).isEqualTo("Passbox");
    }

    static Stream<String> idsPostgresqlRefuses() {
        // Half of a pair stands for no character, and an index takes no entry of this length.
        String tooLong = Stream.generate(() -> unique("")).limit(1000).collect(Collectors.joining());
        return Stream.of("a\0", "a\ud800", "\udc00a", tooLong);
    }

    /** The records are looked up by these before the first one is stored, all in one query. */
    @ParameterizedTest
    @MethodSource("idsPostgresqlRefuses")
    void anIdThatCannotBeStoredIsTheFaultOfTheRecordsThatHaveIt(String bad) {
        String orphan = unique("orphan");
        List<String> referring = List.of(unique("brand"), unique("primary"), unique("category"));

        ImportResult result = catalog.apply(new CatalogBatch(
                List.of(brand(bad, "Bad"), brand(id, "Good")),
                List.of(
                        category(bad, with("slug", "'" + unique("bad") + "'")),
                        category(orphan, record -> record.put("parentSourceId", bad)),
                        category(other, record -> {})),
                List.of(
                        product(bad, with("slug", "'" + unique("bad") + "'")),
                        product(referring.get(0), record -> record.put("brandSourceId", bad)),
                        product(referring.get(1), record -> record.put("primaryCategorySourceId", bad)),
                        product(
                                referring.get(2),
                                record -> record.putArray("categorySourceIds").add(bad)),
                        product(id))));

        assertThat(result.created()).isEqualTo(3);
        assertThat(result.rejected())
                .extracting(Rejected::code)
                .containsExactlyInAnyOrder(
                        "catalog.invalid-brand",
                        "catalog.invalid-category",
                        "catalog.unknown-category",
                        "catalog.invalid-product",
                        "catalog.unknown-brand",
                        "catalog.unknown-category",
                        "catalog.unknown-category");
        assertThat(result.rejected())
                .extracting(Rejected::sourceId)
                .contains(orphan)
                .containsAll(referring);
        // They go to the log.
        assertThat(result.rejected())
                .allSatisfy(rejected ->
                        assertThat(rejected.sourceId() + rejected.detail()).hasSizeLessThan(1000));
        assertThat(pages.findBySlug(id)).isPresent();
    }

    /** The slug is free as far as the routing module knows, so it is the insert that fails, after the slug was given out. */
    @Test
    void aRecordTheDatabaseRefusesLeavesNothingBehind() {
        String occupied = unique("occupied");
        inTransaction(() -> data.product(content().slug(occupied)));

        ImportResult result = catalog.apply(products(product(other), product(id, with("slug", "'" + occupied + "'"))));

        assertThat(result.created()).isEqualTo(1);
        assertThat(result.rejected())
                .extracting(Rejected::sourceId, Rejected::code)
                .containsExactly(tuple(id, "platform.conflict"));
        assertThat(dsl.fetchCount(SLUGS, SLUGS.SLUG.eq(occupied))).isZero();
        assertThat(pages.findBySlug(other)).isPresent();
    }

    /** The fault of no record in particular: the whole batch can be taken again later, and none of it is there now. */
    @Test
    void anyOtherDatabaseErrorTakesTheWholeBatchBack() {
        FixtureTables.execAsMigrator("""
                create or replace function catalog.fail_for_test() returns trigger language plpgsql as
                $$ begin raise exception 'the disk is full'; end $$""");
        FixtureTables.execAsMigrator("create trigger fail_for_test before insert on catalog.products for each row"
                + " when (new.name = 'Fails') execute function catalog.fail_for_test()");
        String group = unique("group");
        try {
            assertThatThrownBy(() -> catalog.apply(new CatalogBatch(
                            List.of(brand(group, "OKS")),
                            List.of(category(group, record -> {})),
                            List.of(product(other), product(id, with("name", "'Fails'"))))))
                    .hasStackTraceContaining("the disk is full");
        } finally {
            FixtureTables.execAsMigrator("drop function catalog.fail_for_test() cascade");
        }

        assertThat(products.findBySourceIds(List.of(id, other))).isEmpty();
        assertThat(taxonomy.findBrandsBySourceIds(List.of(group))).isEmpty();
        assertThat(taxonomy.findCategoriesBySourceIds(List.of(group))).isEmpty();
        assertThat(dsl.fetchCount(SLUGS, SLUGS.SLUG.in(id, other, group))).isZero();
        assertThat(events.heard).isEmpty();
    }

    @Test
    void aListenerThatFailsTakesTheProductTheSlugAndThePageBack() {
        List<Boolean> pageWasThere = new ArrayList<>();
        events.action.set(() -> {
            pageWasThere.add(pages.findBySlug(id).isPresent());
            throw new IllegalStateException("The job could not be stored");
        });

        assertThatThrownBy(() -> catalog.apply(products(product(id)))).hasMessage("The job could not be stored");

        assertThat(pageWasThere).containsExactly(true);
        assertThat(products.findBySourceIds(List.of(id))).isEmpty();
        assertThat(pages.findBySlug(id)).isEmpty();
        assertThat(dsl.fetchCount(SLUGS, SLUGS.SLUG.eq(id))).isZero();
    }

    @Test
    void aCategoryNeedsAParentThatIsThereAndIsNotInsideItself() {
        String fine = unique("fine");
        String orphan = unique("orphan");
        String bad = unique("bad");
        String childOfBad = unique("child");
        String one = unique("one");
        String two = unique("two");

        ImportResult result = catalog.apply(categories(
                category(orphan, with("parentSourceId", "'nowhere'")),
                category(childOfBad, with("parentSourceId", "'" + bad + "'")),
                category(bad, with("name", "null")),
                category(one, with("parentSourceId", "'" + two + "'")),
                category(two, with("parentSourceId", "'" + one + "'")),
                category(fine, record -> {})));

        assertThat(result.created()).isEqualTo(1);
        assertThat(result.rejected())
                .extracting(Rejected::sourceId, Rejected::code)
                .containsExactlyInAnyOrder(
                        tuple(orphan, "catalog.unknown-category"),
                        tuple(childOfBad, "catalog.unknown-category"),
                        tuple(bad, "catalog.invalid-category"),
                        tuple(one, "catalog.invalid-category"),
                        tuple(two, "catalog.invalid-category"));
    }

    @Test
    void aTreeCanBeTurnedUpsideDown() {
        String one = unique("one");
        String two = unique("two");
        catalog.apply(categories(category(one, record -> {}), category(two, with("parentSourceId", "'" + one + "'"))));

        ImportResult result = catalog.apply(
                categories(category(one, with("parentSourceId", "'" + two + "'")), category(two, record -> {})));

        assertThat(result.updated()).isEqualTo(2);
        assertThat(storedCategory(two).content().parentId()).isNull();
        assertThat(storedCategory(one).content().parentId())
                .isEqualTo(storedCategory(two).id());
    }

    @Test
    void aRenamedBrandOrCategoryIsOnThePagesOfTheProductsThatWereThereBefore() {
        String group = unique("group");
        String below = unique("below");
        CatalogBatch first = new CatalogBatch(
                List.of(brand(group, "Old")),
                List.of(
                        category(group, with("name", "'Old'")),
                        category(below, with("parentSourceId", "'" + group + "'"))),
                List.of(
                        product(id, with("brandSourceId", "'" + group + "'")),
                        product(
                                other,
                                with("primaryCategorySourceId", "'" + below + "'")
                                        .andThen(with("brandSourceId", "'" + group + "'")))));
        catalog.apply(first);
        events.heard.clear();

        ImportResult result = catalog.apply(new CatalogBatch(
                List.of(brand(group, "New")),
                List.of(category(group, with("name", "'New'").andThen(with("slug", "'" + group + "-new'")))),
                List.of()));

        assertThat(result.updated()).isEqualTo(2);
        assertThat(pages.findBySlug(id).orElseThrow().content().brand())
                .extracting("name")
                .isEqualTo("New");
        assertThat(pages.findBySlug(other).orElseThrow().content().breadcrumb().getFirst())
                .extracting(CategoryView::name, CategoryView::slug)
                .containsExactly("New", group + "-new");
        assertThat(routes.find(group).orElseThrow().moved()).isTrue();
        assertThat(events.heard)
                .singleElement()
                .satisfies(event -> assertThat(event.changes())
                        .extracting(Change::productId)
                        .containsExactlyInAnyOrder(
                                stored(id).id().value(), stored(other).id().value()));
    }

    /** The same rule for an import as for an edit: the lists of a category are refreshed when they are different. */
    @Test
    void categoriesAreReportedOnlyWhenTheListsInThemChange() {
        String group = unique("group");
        String below = unique("below");
        String maker = unique("maker");
        Consumer<ObjectNode> placed =
                with("primaryCategorySourceId", "'" + below + "'").andThen(with("brandSourceId", "'" + maker + "'"));
        catalog.apply(new CatalogBatch(
                List.of(brand(maker, "Old")),
                List.of(category(group, record -> {}), category(below, with("parentSourceId", "'" + group + "'"))),
                List.of(product(id, placed), product(other, placed))));
        CategoryPage lower = new CategoryPage(storedCategory(below).id().value(), below);
        CategoryPage upper = new CategoryPage(storedCategory(group).id().value(), group);
        CategoryPage renamed = new CategoryPage(upper.id(), group + "-new");

        assertThat(categoriesReportedBy(products(
                        product(id, placed.andThen(with("descriptionHtml", "'<p>New</p>'"))), product(other, placed))))
                .containsExactly(Set.of());
        assertThat(categoriesReportedBy(categories(
                        category(group, with("name", "'New'").andThen(with("slug", "'" + group + "-new'"))))))
                .containsExactly(Set.of(), Set.of());
        assertThat(categoriesReportedBy(new CatalogBatch(List.of(brand(maker, "New")), List.of(), List.of())))
                .containsExactly(Set.of(lower, renamed), Set.of(lower, renamed));
        assertThat(categoriesReportedBy(products(product(id, placed.andThen(with("name", "'New'"))))))
                .containsExactly(Set.of(lower, renamed));
    }

    /** The page with all products shows how many are in each of them, and nothing else that the import changes. */
    @Test
    void aProductThatOnlyMovesToAnotherTopCategoryChangesThePageOfAllProducts() {
        String from = unique("from");
        String to = unique("to");
        catalog.apply(new CatalogBatch(
                List.of(),
                List.of(category(from, record -> {}), category(to, record -> {})),
                List.of(
                        product(id, with("primaryCategorySourceId", "'" + from + "'")),
                        product(other, with("primaryCategorySourceId", "'" + from + "'")))));
        events.heard.clear();

        catalog.apply(products(
                product(id, with("primaryCategorySourceId", "'" + to + "'")),
                product(other, with("primaryCategorySourceId", "'" + from + "'").andThen(with("summary", "'New'")))));

        assertThat(events.heard)
                .singleElement()
                .satisfies(event -> assertThat(event.changes())
                        .extracting(Change::productId, Change::listed)
                        .containsExactlyInAnyOrder(
                                tuple(stored(id).id().value(), true),
                                tuple(stored(other).id().value(), false)));
    }

    @Test
    void theSeoTextsOfACategoryAreStoredAndFollowTheFile() {
        catalog.apply(categories(
                category(id, with("seoTitle", "' Van | OKS '").andThen(with("seoDescription", "'Các loại van'")))));
        assertThat(storedCategory(id).content())
                .extracting(Category.Content::seoTitle, Category.Content::seoDescription)
                .containsExactly("Van | OKS", "Các loại van");

        ImportResult result = catalog.apply(categories(category(id, with("seoTitle", "'Van'"))));

        assertThat(result.updated()).isEqualTo(1);
        assertThat(storedCategory(id).content())
                .extracting(Category.Content::seoTitle, Category.Content::seoDescription)
                .containsExactly("Van", null);
    }

    @Test
    void aCategoryWithSeoTextsThatAreTooLongIsRefusedAndTheOthersAreStored() {
        ImportResult result = catalog.apply(categories(
                category(id, record -> record.put("seoTitle", "t".repeat(301))), category(other, record -> {})));

        assertThat(result.created()).isEqualTo(1);
        assertThat(result.rejected())
                .extracting(Rejected::sourceId, Rejected::code)
                .containsExactly(tuple(id, "catalog.invalid-category"));
        assertThat(slugsOfCategoriesReported()).containsExactly(Set.of(other));
    }

    @Test
    void newCategoriesAreOneEventAndABatchWithoutAChangeToAnyIsNone() {
        CatalogBatch batch = categories(category(id, record -> {}), category(other, record -> {}));

        catalog.apply(batch);
        assertThat(slugsOfCategoriesReported()).containsExactly(Set.of(id, other));

        events.heardOfCategories.clear();
        catalog.apply(batch);
        catalog.apply(products(product(unique("p"), with("primaryCategorySourceId", "'" + id + "'"))));
        assertThat(events.heardOfCategories).isEmpty();
    }

    /** The former ones redirect to the current one. Those that are as before are not named. */
    @Test
    void aCategoryWithAnotherSlugIsReportedWithEveryAddressItEverHad() {
        String second = unique("second");
        String third = unique("third");
        catalog.apply(categories(category(id, record -> {}), category(other, record -> {})));
        catalog.apply(categories(category(id, with("slug", "'" + second + "'"))));
        events.heardOfCategories.clear();

        catalog.apply(categories(category(id, with("slug", "'" + third + "'")), category(other, record -> {})));

        assertThat(slugsOfCategoriesReported()).containsExactly(Set.of(id, second, third));
    }

    /** Neither is on the page of a product; the products of a large category would be read for nothing. */
    @ParameterizedTest
    @CsvSource(
            quoteCharacter = '`',
            value = {"seoTitle, 'New'", "seoDescription, 'New'", "position, 5"})
    void whatOnlyPagesOfCategoriesShowRebuildsNoProduct(String member, String value) {
        catalog.apply(new CatalogBatch(
                List.of(),
                List.of(category(other, record -> {})),
                List.of(product(id, with("primaryCategorySourceId", "'" + other + "'")))));
        events.heard.clear();
        events.heardOfCategories.clear();
        // A rebuild would put it back.
        dsl.deleteFrom(CATEGORY_PRODUCTS)
                .where(CATEGORY_PRODUCTS.PRODUCT_ID.eq(stored(id).id().value()))
                .execute();

        ImportResult result = catalog.apply(categories(category(other, with(member, value))));

        assertThat(result.updated()).isEqualTo(1);
        assertThat(events.heard).isEmpty();
        assertThat(slugsOfCategoriesReported()).containsExactly(Set.of());
        assertThat(dsl.fetchCount(
                        CATEGORY_PRODUCTS,
                        CATEGORY_PRODUCTS.PRODUCT_ID.eq(stored(id).id().value())))
                .isZero();
    }

    /** Those that did not change too: they can name one that did. */
    @Test
    void aChangeToOneCategoryNamesThePagesOfAll() {
        catalog.apply(categories(category(id, record -> {}), category(other, record -> {})));
        events.heardOfCategories.clear();

        catalog.apply(categories(category(id, with("name", "'New'"))));

        assertThat(events.heardOfCategories).singleElement().satisfies(event -> {
            assertThat(event.slugs()).isEmpty();
            assertThat(event.allCategories()).contains(id, other).isEqualTo(taxonomy.findCategorySlugs());
        });
    }

    private List<Set<String>> slugsOfCategoriesReported() {
        return events.heardOfCategories.stream().map(CategoriesChanged::slugs).toList();
    }

    private List<Set<CategoryPage>> categoriesReportedBy(CatalogBatch batch) {
        events.heard.clear();
        catalog.apply(batch);
        return events.heard.stream()
                .flatMap(event -> event.changes().stream())
                .map(Change::categories)
                .toList();
    }

    @Test
    void anotherSlugOrVisibilityIsReportedWithEveryAddressOfTheProduct() {
        String renamed = unique("renamed");
        catalog.apply(products(product(id)));
        catalog.apply(products(product(id, with("slug", "'" + renamed + "'"))));
        events.heard.clear();

        catalog.apply(products(product(id, with("slug", "'" + renamed + "'").andThen(with("status", "'DRAFT'")))));

        assertThat(stored(id).content().status()).isEqualTo(ProductStatus.DRAFT);
        assertThat(pages.findBySlug(renamed)).isEmpty();
        assertThat(events.heard)
                .singleElement()
                .satisfies(event -> assertThat(event.changes())
                        .singleElement()
                        .satisfies(change -> assertThat(change.slugs()).containsExactlyInAnyOrder(id, renamed)));
    }

    @Test
    void picturesOfTheFormerShopMoveToHttpsAndOthersThatCannotBeShownAreReported() {
        ImportResult result = catalog.apply(products(
                product(other),
                product(
                        id,
                        record -> record.put("name", "Que hàn")
                                .put(
                                        "descriptionHtml",
                                        "<p><img src=\"http://bizweb.dktcdn.net/files/a.jpg?v=1\">"
                                                + "<img src=\"http://bizweb.dktcdn.net.evil.example/b.jpg\">"
                                                + "<img src=\"http://other.example/c.jpg\"></p>")
                                .putArray("media")
                                .addObject()
                                .put("url", "http://bizweb.dktcdn.net/products/d.jpg"))));

        assertThat(result.created()).isEqualTo(2);
        assertThat(stored(id).content().descriptionHtml())
                .isEqualTo("<p><img src=\"https://bizweb.dktcdn.net/files/a.jpg?v=1\"></p>");
        assertThat(stored(id).content().media().getFirst().url().value())
                .isEqualTo("https://bizweb.dktcdn.net/products/d.jpg");
        assertThat(result.warnings()).singleElement().satisfies(warning -> {
            assertThat(warning.sourceId()).isEqualTo(id);
            assertThat(warning.detail())
                    .contains("Que hàn", "http://bizweb.dktcdn.net.evil.example/b.jpg", "http://other.example/c.jpg")
                    .doesNotContain("a.jpg");
        });
    }

    @Test
    void aRejectedProductLosesNoPictures() {
        String taken = unique("taken");
        catalog.apply(products(product(taken)));
        Consumer<ObjectNode> withPicture = with("descriptionHtml", "'<p>a<img src=http://other.example/a.jpg></p>'");

        ImportResult result = catalog.apply(products(
                product(id, withPicture.andThen(with("slug", "'" + taken + "'"))),
                product(unique("bad"), withPicture.andThen(with("status", "null"))),
                product(other, withPicture)));

        assertThat(result.rejected()).hasSize(2);
        assertThat(result.warnings()).extracting(Warning::sourceId).containsExactly(other);
        assertThat(catalog.apply(products(product(other, withPicture))).warnings())
                .extracting(Warning::sourceId)
                .containsExactly(other);
    }

    /** Both find nothing stored before the first one commits. */
    @Test
    void aSecondImportOfTheSameNewProductsIsRefusedAndLeavesNothingHalfDone() throws Exception {
        String slug = unique("elsewhere");
        CatalogBatch sameSlug = products(product(id), product(other));
        CatalogBatch anotherSlug = products(product(id, with("slug", "'" + slug + "'")));

        List<CompletableFuture<ImportResult>> second =
                whileUncommitted(() -> catalog.apply(sameSlug), sameSlug, anotherSlug);

        assertThat(second.get(0).get(10, TimeUnit.SECONDS).rejected())
                .extracting(Rejected::code)
                .containsExactly("routing.slug-taken", "routing.slug-taken");
        assertThat(second.get(1).get(10, TimeUnit.SECONDS).rejected())
                .extracting(Rejected::code)
                .containsExactly("platform.conflict");
        assertThat(products.findBySourceIds(List.of(id, other))).hasSize(2);
        assertThat(dsl.fetchCount(SLUGS, SLUGS.SLUG.eq(slug))).isZero();
        assertThat(catalog.apply(sameSlug).unchanged()).isEqualTo(2);
    }

    /** Brands and categories are read after the wait, so the second import finds those of the first. */
    @Test
    void aSecondImportOfTheSameNewCategoriesFindsThemUnchanged() throws Exception {
        CatalogBatch batch =
                new CatalogBatch(List.of(brand(id, "OKS")), List.of(category(id, record -> {})), List.of());

        List<CompletableFuture<ImportResult>> second = whileUncommitted(() -> catalog.apply(batch), batch);

        assertThat(second.getFirst().get(10, TimeUnit.SECONDS))
                .isEqualTo(new ImportResult(0, 0, 2, List.of(), List.of()));
    }

    @Test
    void aProductThatIsEditedMeanwhileKeepsTheEdit() throws Exception {
        catalog.apply(products(product(id), product(other)));

        List<CompletableFuture<ImportResult>> imported = whileUncommitted(
                () -> data.edit(
                        stored(id), ContentBuilder.like(stored(id).content()).name("Edited")),
                products(product(id, with("name", "'Imported'")), product(other, with("name", "'Imported'"))));

        ImportResult result = imported.getFirst().get(10, TimeUnit.SECONDS);
        assertThat(result.updated()).isEqualTo(1);
        assertThat(result.rejected()).extracting(Rejected::code).containsExactly("platform.precondition-failed");
        assertThat(stored(id).content().name()).isEqualTo("Edited");
        assertThat(stored(other).content().name()).isEqualTo("Imported");
    }

    /** In the order of the file each would wait for what the other one has. */
    @Test
    void twoImportsWithTheSameProductsInAnotherOrderAreNoDeadlock() throws Exception {
        List<String> ids = List.of(id, other, unique("c"), unique("d"), unique("e"), unique("f"));
        catalog.apply(new CatalogBatch(
                List.of(), List.of(), ids.stream().map(ImportRecords::product).toList()));

        for (int round = 0; round < 10; round++) {
            assertThat(importedInBothOrders(ids))
                    .extracting(Rejected::code)
                    .allMatch("platform.precondition-failed"::equals);
            // New ones have no id yet that would give them an order.
            assertThat(importedInBothOrders(
                            Stream.generate(() -> unique("new")).limit(20).toList()))
                    .extracting(Rejected::code)
                    .allMatch("routing.slug-taken"::equals);
        }
    }

    /** At the same time, by two imports that want different names. */
    private List<Rejected> importedInBothOrders(List<String> ids) throws Exception {
        CyclicBarrier together = new CyclicBarrier(2);
        List<CompletableFuture<ImportResult>> imports = new ArrayList<>();
        for (List<String> order : List.of(ids, ids.reversed())) {
            String name = "'" + unique("name") + "'";
            CatalogBatch batch = new CatalogBatch(
                    List.of(),
                    List.of(),
                    order.stream().map(one -> product(one, with("name", name))).toList());
            imports.add(CompletableFuture.supplyAsync(() -> {
                try {
                    together.await(10, TimeUnit.SECONDS);
                } catch (Exception e) {
                    throw new IllegalStateException(e);
                }
                return catalog.apply(batch);
            }));
        }
        List<Rejected> rejected = new ArrayList<>();
        for (CompletableFuture<ImportResult> done : imports) {
            rejected.addAll(done.get(20, TimeUnit.SECONDS).rejected());
        }
        return rejected;
    }

    /**
     * Runs {@code first} in a transaction and starts the imports. As soon as all of them wait for it, or for each other, it
     * commits.
     */
    private List<CompletableFuture<ImportResult>> whileUncommitted(Runnable first, CatalogBatch... then) {
        return inTransaction(() -> {
            first.run();
            int session = dsl.fetchSingle("select pg_backend_pid()").get(0, Integer.class);
            List<CompletableFuture<ImportResult>> running = Arrays.stream(then)
                    .map(batch -> CompletableFuture.supplyAsync(() -> catalog.apply(batch)))
                    .toList();
            await().atMost(Duration.ofSeconds(4)).until(() -> sessionsWaitingFor(session) == then.length);
            return running;
        });
    }

    /** As in AdminProductTransactionTests: other tests use the same PostgreSQL. */
    private int sessionsWaitingFor(int session) {
        return dsl.fetchSingle("""
                        with recursive waiting(pid) as (
                            select ?::int
                            union
                            select l.pid
                            from (select distinct pid from pg_locks where not granted) l
                            join waiting w on w.pid = any(pg_blocking_pids(l.pid))
                        )
                        select count(*)::int - 1 from waiting
                        """, session).get(0, Integer.class);
    }

    private <T> T inTransaction(Supplier<T> work) {
        return Objects.requireNonNull(new TransactionTemplate(transactions).execute(status -> work.get()));
    }

    private Product stored(String sourceId) {
        return products.findBySourceIds(List.of(sourceId)).getFirst();
    }

    private Category storedCategory(String sourceId) {
        return taxonomy.findCategoriesBySourceIds(List.of(sourceId)).getFirst();
    }

    private int auditEntries(Product product) {
        return dsl.fetchCount(
                AUDIT_LOG, AUDIT_LOG.ENTITY_ID.eq(product.id().value().toString()));
    }
}
