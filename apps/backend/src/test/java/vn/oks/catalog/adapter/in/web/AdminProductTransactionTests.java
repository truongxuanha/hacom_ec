package vn.oks.catalog.adapter.in.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static vn.oks.catalog.CatalogTestData.unique;
import static vn.oks.catalog.ContentBuilder.content;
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
import vn.oks.catalog.domain.Product;
import vn.oks.catalog.events.ProductsChanged;
import vn.oks.routing.RouteLookup;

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

        List<CompletableFuture<Integer>> answers =
                Objects.requireNonNull(new TransactionTemplate(transactions).execute(status -> {
                    dsl.selectFrom(PRODUCTS)
                            .where(PRODUCTS.ID.eq(product.id().value()))
                            .forUpdate()
                            .execute();
                    List<CompletableFuture<Integer>> running = List.of(saving(one), saving(other));
                    await().atMost(Duration.ofSeconds(4)).until(() -> blockedSessions() == 2);
                    return running;
                }));

        assertThat(answers)
                .extracting(answer -> answer.get(10, TimeUnit.SECONDS))
                .containsExactlyInAnyOrder(200, 412);
        Product stored = products.findById(product.id()).orElseThrow();
        assertThat(stored.version()).isEqualTo(1);
        assertThat(routes.find(product.content().slug()).orElseThrow().slug())
                .isEqualTo(stored.content().slug());
        assertThat(state().auditEntries()).isEqualTo(1);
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

    private int blockedSessions() {
        return dsl.fetchSingle("select count(distinct pid) from pg_locks where not granted")
                .get(0, Integer.class);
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
