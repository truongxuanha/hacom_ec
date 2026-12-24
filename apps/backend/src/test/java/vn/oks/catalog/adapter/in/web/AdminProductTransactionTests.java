package vn.oks.catalog.adapter.in.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static vn.oks.catalog.CatalogTestData.unique;
import static vn.oks.catalog.ContentBuilder.content;
import static vn.oks.catalog.ContentBuilder.like;
import static vn.oks.jooq.catalog.Tables.BRANDS;
import static vn.oks.jooq.catalog.Tables.PRODUCTS;
import static vn.oks.jooq.identity.Tables.AUDIT_LOG;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import org.jooq.DSLContext;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestComponent;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.json.JsonMapper;
import vn.oks.TestcontainersConfiguration;
import vn.oks.catalog.CatalogTestData;
import vn.oks.catalog.adapter.in.web.AdminProductClient.Form;
import vn.oks.catalog.application.port.out.ProductPages;
import vn.oks.catalog.application.port.out.ProductRepository;
import vn.oks.catalog.domain.Brand;
import vn.oks.catalog.domain.Product;
import vn.oks.catalog.events.ProductsChanged;
import vn.oks.routing.EntityRef;
import vn.oks.routing.EntityType;
import vn.oks.routing.RouteLookup;
import vn.oks.routing.SlugRegistry;

/** An edit writes to three modules. All of it is there afterwards, or none. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("api")
@Import({
    TestcontainersConfiguration.class,
    CatalogTestData.class,
    AdminProductTransactionTests.LastWordBeforeCommit.class
})
class AdminProductTransactionTests {

    /** Whoever listens to the event does so in the transaction, and can still make it fail when all else is written. */
    @TestComponent
    static class LastWordBeforeCommit {

        final AtomicReference<@Nullable Runnable> action = new AtomicReference<>();

        @TransactionalEventListener(phase = TransactionPhase.BEFORE_COMMIT)
        void on(ProductsChanged event) {
            Runnable next = action.get();
            if (next != null) {
                next.run();
            }
        }
    }

    @Autowired
    private MockMvc mvc;

    @Autowired
    private JsonMapper json;

    @Autowired
    private CatalogTestData data;

    @Autowired
    private ProductRepository products;

    @Autowired
    private ProductPages pages;

    @Autowired
    private RouteLookup routes;

    @Autowired
    private SlugRegistry slugs;

    @Autowired
    private DSLContext dsl;

    @Autowired
    private PlatformTransactionManager transactions;

    @Autowired
    private LastWordBeforeCommit listener;

    private AdminProductClient admin;
    private Product product;
    private String slug;

    @BeforeEach
    void aProductOpenInAnEditor() {
        admin = new AdminProductClient(mvc, json);
        product = Objects.requireNonNull(
                new TransactionTemplate(transactions).execute(status -> data.complete(content())));
        slug = unique("new");
    }

    @AfterEach
    void nobodyListens() {
        listener.action.set(null);
    }

    /** What the parts of the application see of the product. */
    private record State(String name, long version, boolean slugLeadsToIt, boolean hasPage, int auditEntries) {}

    private static final State BEFORE = new State("Passbox", 0, false, false, 0);
    private static final State AFTER = new State("Renamed", 1, true, true, 1);

    @Test
    void anEditCommitsTheProductItsSlugItsPageAndTheAuditTogether() throws Exception {
        assertThat(state()).isEqualTo(BEFORE);

        admin.edit(product, form -> form.put("name", "Renamed").put("slug", slug))
                .andExpect(status().isOk());

        assertThat(state()).isEqualTo(AFTER);
    }

    @Test
    void aListenerThatFailsTakesAllOfItBack() throws Exception {
        List<State> seen = new ArrayList<>();
        listener.action.set(() -> {
            seen.add(state());
            throw new IllegalStateException("The job could not be stored");
        });

        admin.edit(product, form -> form.put("name", "Renamed").put("slug", slug))
                .andExpect(status().isInternalServerError());

        // It failed when everything had been written, not before.
        assertThat(seen).containsExactly(AFTER);
        assertThat(state()).isEqualTo(BEFORE);
        assertThat(pages.findBySlug(product.content().slug())).isPresent();
    }

    /** Both have passed the first look at the version, so it is the write that has to tell them apart. */
    @Test
    void ofTwoEditsAtOnceWithTheSameVersionOneIsRefused() throws Exception {
        Form one = admin.open(product);
        Form other = admin.open(product);
        one.content().put("name", "One").put("slug", slug);
        other.content().put("name", "Other").put("slug", unique("other"));

        List<CompletableFuture<Integer>> answers = whileUncommitted(
                () -> dsl.selectFrom(PRODUCTS)
                        .where(PRODUCTS.ID.eq(product.id().value()))
                        .forUpdate()
                        .execute(),
                List.of(one, other),
                () -> {});

        assertThat(answers)
                .extracting(answer -> answer.get(10, TimeUnit.SECONDS))
                .containsExactlyInAnyOrder(200, 412);
        Product stored = products.findById(product.id()).orElseThrow();
        assertThat(stored.version()).isEqualTo(1);
        assertThat(routes.find(product.content().slug()).orElseThrow().slug())
                .isEqualTo(stored.content().slug());
        assertThat(state().auditEntries()).isEqualTo(1);
    }

    /**
     * What an import does in one transaction: a category, then a product with its slug. With the slug of the product in hand,
     * an edit that then waits for the category would keep the import waiting for the slug.
     */
    @Test
    void anImportThatWritesACategoryAndTheSameProductIsNoDeadlock() throws Exception {
        Form form = admin.open(product);
        form.content().put("name", "Edited").put("slug", unique("edited"));

        List<CompletableFuture<Integer>> answers =
                whileUncommitted(() -> data.category("Imported", null), List.of(form), () -> {
                    slugs.assign(new EntityRef(EntityType.PRODUCT, product.id().value()), slug, true);
                    data.edit(product, like(product.content()).name("Imported").slug(slug));
                });

        // The import has changed what the editor had read.
        assertThat(answers.getFirst().get(10, TimeUnit.SECONDS)).isEqualTo(412);
        assertThat(state()).isEqualTo(new State("Imported", 1, true, true, 0));
    }

    /** Looked up before the wait, the brand would still be there, and the foreign key would refuse the product. */
    @Test
    void aBrandDeletedWhileTheEditWaitsIsUnknown() throws Exception {
        Brand brand =
                Objects.requireNonNull(new TransactionTemplate(transactions).execute(status -> data.brand("Deleted")));
        Form form = admin.open(product);
        form.content().put("brandId", brand.id().value().toString());

        List<CompletableFuture<Integer>> answers = whileUncommitted(
                () -> {
                    // Any write to a brand or category holds off the products.
                    data.rename(brand, "Going");
                    dsl.deleteFrom(BRANDS)
                            .where(BRANDS.ID.eq(brand.id().value()))
                            .execute();
                },
                List.of(form),
                () -> {});

        assertThat(answers.getFirst().get(10, TimeUnit.SECONDS)).isEqualTo(422);
        assertThat(state()).isEqualTo(BEFORE);
    }

    @Test
    void aSlugTakenWhileTheEditWaitsIsRefusedAsTaken() throws Exception {
        Form form = admin.open(product);
        form.content().put("slug", slug);

        List<CompletableFuture<Integer>> answers =
                whileUncommitted(() -> data.complete(content().slug(slug)), List.of(form), () -> {});

        assertThat(answers.getFirst().get(10, TimeUnit.SECONDS)).isEqualTo(409);
        assertThat(products.findById(product.id()).orElseThrow().version()).isZero();
    }

    /**
     * Saves the forms while the transaction of {@code first} is open. As soon as all of them wait for it, {@code rest} runs in
     * that transaction, which then commits.
     *
     * @return the status of each answer
     */
    private List<CompletableFuture<Integer>> whileUncommitted(Runnable first, List<Form> forms, Runnable rest) {
        return Objects.requireNonNull(new TransactionTemplate(transactions).execute(status -> {
            first.run();
            int session = dsl.fetchSingle("select pg_backend_pid()").get(0, Integer.class);
            List<CompletableFuture<Integer>> running =
                    forms.stream().map(this::saving).toList();
            await().atMost(Duration.ofSeconds(4)).until(() -> sessionsWaitingFor(session) == forms.size());
            rest.run();
            return running;
        }));
    }

    private CompletableFuture<Integer> saving(Form form) {
        return CompletableFuture.supplyAsync(() -> {
            try {
                return admin.save(product, form).andReturn().getResponse().getStatus();
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
        });
    }

    /**
     * Those that wait for a lock of this session, or for one of a session that does. Other tests use the same PostgreSQL, and
     * their waiting is none of our business. The database would not tell all of them apart: pg_locks has none for the wait
     * for a row.
     */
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

    private State state() {
        Product stored = products.findById(product.id()).orElseThrow();
        return new State(
                stored.content().name(),
                stored.version(),
                routes.find(slug)
                        .filter(route -> route.entity().id().equals(product.id().value()))
                        .isPresent(),
                pages.findBySlug(slug).isPresent(),
                dsl.fetchCount(
                        AUDIT_LOG, AUDIT_LOG.ENTITY_ID.eq(product.id().value().toString())));
    }
}
