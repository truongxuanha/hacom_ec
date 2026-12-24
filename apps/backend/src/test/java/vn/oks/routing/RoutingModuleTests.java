package vn.oks.routing;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.modulith.test.ApplicationModuleTest;
import org.springframework.modulith.test.ApplicationModuleTest.BootstrapMode;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import vn.oks.TestcontainersConfiguration;
import vn.oks.routing.RouteLookup.Route;
import vn.oks.routing.SlugRegistry.SlugChange;
import vn.oks.routing.domain.RoutingErrorCode;
import vn.oks.shared.error.DomainException;
import vn.oks.testsupport.TestContainers;

/** The module through its public API, with real transactions: every test uses entities and slugs of its own. */
// Platform is named for the clock, which the module uses through a type of the JDK.
@ApplicationModuleTest(mode = BootstrapMode.DIRECT_DEPENDENCIES, extraIncludes = "platform")
@ActiveProfiles("api")
@Import(TestcontainersConfiguration.class)
class RoutingModuleTests {

    @Autowired
    private SlugRegistry registry;

    @Autowired
    private RouteLookup routes;

    @Autowired
    private PlatformTransactionManager transactions;

    private EntityRef pump;
    private EntityRef valve;

    private String a;
    private String b;
    private String c;

    // Not in the fields: the module test annotation keeps one instance of this class for all of its tests.
    @BeforeEach
    void newEntitiesAndSlugs() {
        pump = product();
        valve = product();
        String test = UUID.randomUUID().toString();
        a = "a-" + test;
        b = "b-" + test;
        c = "c-" + test;
    }

    @Test
    void findsTheEntityOfASlug() {
        SlugChange change = assign(pump, a, true);

        assertThat(change).isEqualTo(new SlugChange(a, null, true));
        assertThat(routes.find(a)).contains(new Route(pump, a, false));
        assertThat(routes.find(b)).isEmpty();
        assertThat(routes.find("Not A Slug")).isEmpty();
    }

    /** Straight to the current slug: a chain of redirects costs the visitor time and the page its rank. */
    @Test
    void everyFormerSlugLeadsToTheCurrentOne() {
        assign(pump, a, true);

        assertThat(assign(pump, b, true)).isEqualTo(new SlugChange(b, a, false));
        assertThat(assign(pump, c, true)).isEqualTo(new SlugChange(c, b, false));

        assertThat(routes.find(a)).contains(new Route(pump, c, true));
        assertThat(routes.find(b)).contains(new Route(pump, c, true));
        assertThat(routes.find(c)).contains(new Route(pump, c, false));
    }

    @Test
    void anEntityMayTakeBackAFormerSlug() {
        assign(pump, a, true);
        assign(pump, b, true);

        assertThat(assign(pump, a, true)).isEqualTo(new SlugChange(a, b, false));

        assertThat(routes.find(a)).contains(new Route(pump, a, false));
        assertThat(routes.find(b)).contains(new Route(pump, a, true));
    }

    @Test
    void sameSlugAgainChangesNothing() {
        assign(pump, a, true);

        assertThat(assign(pump, a, true)).isEqualTo(new SlugChange(a, null, false));
        assertThat(routes.find(a)).contains(new Route(pump, a, false));
    }

    @Test
    void refusesTheSlugOfAnotherEntity() {
        assign(pump, a, true);
        assign(valve, b, true);

        assertTaken(() -> assign(valve, a, true));

        assertThat(routes.find(a)).contains(new Route(pump, a, false));
        assertThat(routes.find(b)).contains(new Route(valve, b, false));
    }

    /** The old address of one page must not start to show another. */
    @Test
    void refusesAFormerSlugOfAnotherEntity() {
        assign(pump, a, true);
        assign(pump, b, true);

        assertTaken(() -> assign(valve, a, true));

        assertThat(routes.find(a)).contains(new Route(pump, b, true));
    }

    /** The same id under another type is another entity. */
    @Test
    void typesShareOneNamespace() {
        EntityRef category = new EntityRef(EntityType.CATEGORY, pump.id());
        assign(pump, a, true);

        assertTaken(() -> assign(category, a, true));
        assign(category, b, true);

        assertThat(routes.find(a)).contains(new Route(pump, a, false));
        assertThat(routes.find(b)).contains(new Route(category, b, false));
    }

    @Test
    void aHiddenEntityIsNotFoundByAnySlugButKeepsThem() {
        assign(pump, a, true);

        assertThat(assign(pump, b, false)).isEqualTo(new SlugChange(b, a, true));

        assertThat(routes.find(a)).isEmpty();
        assertThat(routes.find(b)).isEmpty();
        assertTaken(() -> assign(valve, a, true));
        assertTaken(() -> assign(valve, b, true));

        assertThat(assign(pump, b, true)).isEqualTo(new SlugChange(b, null, true));
        assertThat(routes.find(a)).contains(new Route(pump, b, true));
    }

    /** For whoever has to refresh them: hidden or not, and also when nothing changed. */
    @Test
    void anEntityHasItsCurrentAndItsFormerSlugs() {
        assertThat(registry.slugsOf(pump)).isEmpty();
        assign(pump, a, true);
        assign(pump, b, false);
        assign(valve, c, true);

        assertThat(registry.slugsOf(pump)).containsExactlyInAnyOrder(a, b);
        assertThat(registry.slugsOf(new EntityRef(EntityType.CATEGORY, pump.id())))
                .isEmpty();
    }

    /** Before anybody else can see it. */
    @Test
    void aSlugAssignedInTheSameTransactionIsAmongThem() {
        assign(pump, a, true);

        inTransaction().executeWithoutResult(status -> {
            registry.assign(pump, b, true);
            assertThat(registry.slugsOf(pump)).containsExactlyInAnyOrder(a, b);
        });
    }

    /** A draft was not visible before it existed, so nothing has to be refreshed. */
    @Test
    void aNewHiddenEntityChangesNoVisibility() {
        assertThat(assign(pump, a, false)).isEqualTo(new SlugChange(a, null, false));
    }

    @Test
    void rollsBackWithTheCaller() {
        assign(pump, a, true);

        inTransaction().executeWithoutResult(status -> {
            registry.assign(pump, b, true);
            status.setRollbackOnly();
        });

        assertThat(routes.find(a)).contains(new Route(pump, a, false));
        assertThat(routes.find(b)).isEmpty();
    }

    @Test
    void needsTheTransactionOfTheCaller() {
        assertThatThrownBy(() -> registry.assign(pump, a, true)).isInstanceOf(IllegalTransactionStateException.class);
    }

    /** The second one waits for the first and is then refused like anybody else, not with a database error. */
    @Test
    void ofTwoWhoWantTheSameSlugAtOnceOneIsRefused() throws Exception {
        whileUncommitted(() -> registry.assign(pump, a, true), () -> assertTaken(() -> assign(valve, a, true)));

        assertThat(routes.find(a)).contains(new Route(pump, a, false));
    }

    /** The slug becomes a former one of the pump at the same moment as the valve asks for it. */
    @Test
    void aSlugBeingGivenUpIsStillRefusedToOthers() throws Exception {
        assign(pump, a, true);

        whileUncommitted(() -> registry.assign(pump, b, true), () -> assertTaken(() -> assign(valve, a, true)));

        assertThat(routes.find(a)).contains(new Route(pump, b, true));
    }

    @Test
    void twoRenamesOfOneEntityAtOnceEndWithOneCurrentSlug() throws Exception {
        assign(pump, a, true);

        whileUncommitted(
                () -> registry.assign(pump, b, true),
                () -> assertThat(assign(pump, c, true)).isEqualTo(new SlugChange(c, b, false)));

        assertThat(routes.find(a)).contains(new Route(pump, c, true));
        assertThat(routes.find(b)).contains(new Route(pump, c, true));
    }

    /** Runs {@code second} in another thread while the transaction of {@code first} is open, then commits it. */
    private void whileUncommitted(Runnable first, Runnable second) throws Exception {
        CountDownLatch started = new CountDownLatch(1);
        CompletableFuture<Void> other = inTransaction().execute(status -> {
            first.run();
            CompletableFuture<Void> running = CompletableFuture.runAsync(() -> {
                started.countDown();
                second.run();
            });
            awaitBlocked(started, running);
            return running;
        });
        assertThat(other).isNotNull();
        other.get(10, TimeUnit.SECONDS);
    }

    /** The other one must be waiting for the lock: finished would mean it never saw the open transaction. */
    private static void awaitBlocked(CountDownLatch started, CompletableFuture<Void> running) {
        try {
            assertThat(started.await(5, TimeUnit.SECONDS)).isTrue();
            Thread.sleep(300);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
        assertThat(running).isNotDone();
    }

    /**
     * The text is written out, record name and all, because an instance of the version before or after this one has to ask
     * for the same lock during a deployment.
     */
    @Test
    void theLockOfAnEntityKeepsItsName() {
        EntityRef entity = new EntityRef(EntityType.PRODUCT, UUID.fromString("0198c0de-0000-7000-8000-00000000abcd"));

        inTransaction().executeWithoutResult(status -> {
            status.setRollbackOnly();
            registry.assign(entity, a, true);

            assertThat(anotherInstanceGetsTheLock(
                            "routing.slugs:EntityRef[type=PRODUCT, id=0198c0de-0000-7000-8000-00000000abcd]"))
                    .isFalse();
            assertThat(anotherInstanceGetsTheLock(
                            "routing.slugs:EntityRef[type=PRODUCT, id=0198c0de-0000-7000-8000-00000000abce]"))
                    .isTrue();
        });
    }

    private static boolean anotherInstanceGetsTheLock(String text) {
        try (Connection connection =
                        DriverManager.getConnection(TestContainers.POSTGRES.getJdbcUrl(), "oks_app", "oks_app");
                Statement statement = connection.createStatement();
                ResultSet result = statement.executeQuery(
                        "select pg_try_advisory_xact_lock(hashtextextended('" + text + "', 0))")) {
            result.next();
            return result.getBoolean(1);
        } catch (SQLException e) {
            throw new IllegalStateException(e);
        }
    }

    private SlugChange assign(EntityRef entity, String slug, boolean visible) {
        SlugChange change = inTransaction().execute(status -> registry.assign(entity, slug, visible));
        assertThat(change).isNotNull();
        return change;
    }

    private TransactionTemplate inTransaction() {
        return new TransactionTemplate(transactions);
    }

    private static void assertTaken(Runnable assignment) {
        assertThatThrownBy(assignment::run)
                .isInstanceOfSatisfying(
                        DomainException.class,
                        refused -> assertThat(refused.errorCode()).isEqualTo(RoutingErrorCode.SLUG_TAKEN));
    }

    private static EntityRef product() {
        return new EntityRef(EntityType.PRODUCT, UUID.randomUUID());
    }
}
