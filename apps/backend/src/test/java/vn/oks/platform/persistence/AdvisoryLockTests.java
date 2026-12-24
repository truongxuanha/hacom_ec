package vn.oks.platform.persistence;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.function.Consumer;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.jooq.DSLContext;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.support.TransactionTemplate;
import vn.oks.TestcontainersConfiguration;
import vn.oks.testsupport.TestContainers;

/**
 * The other side of each test is plain SQL with the keys written out, as an instance of the version before or after this one
 * would send it. A test that fails here because a key was changed is right: the two versions would no longer wait for each
 * other during a deployment.
 */
@SpringBootTest
@ActiveProfiles("api")
@Import(TestcontainersConfiguration.class)
class AdvisoryLockTests {

    private static final String BOOTSTRAP = "7100001";
    private static final String TAXONOMY = "7100002";

    @Autowired
    private DSLContext dsl;

    @Autowired
    private TransactionTemplate tx;

    @Test
    void anExclusiveLockKeepsEverybodyOutUntilTheTransactionEnds() {
        holding(AdvisoryLock.BOOTSTRAP_ADMIN::acquire, () -> {
            assertThat(othersGet("pg_try_advisory_xact_lock", BOOTSTRAP)).isFalse();
            assertThat(othersGet("pg_try_advisory_xact_lock_shared", BOOTSTRAP)).isFalse();
            assertThat(othersGet("pg_try_advisory_xact_lock", TAXONOMY)).isTrue();
        });
        assertThat(othersGet("pg_try_advisory_xact_lock", BOOTSTRAP)).isTrue();

        holding(
                AdvisoryLock.CATALOG_TAXONOMY::acquire,
                () -> assertThat(othersGet("pg_try_advisory_xact_lock", TAXONOMY))
                        .isFalse());
    }

    @ParameterizedTest
    @CsvSource({"MEDIA_CLAIM, 7100003", "MEDIA_ANNOUNCE, 7100004"})
    void theLocksOfMediaKeepTheirNumbers(AdvisoryLock lock, String number) {
        holding(
                lock::acquire,
                () -> assertThat(othersGet("pg_try_advisory_xact_lock", number)).isFalse());
        assertThat(othersGet("pg_try_advisory_xact_lock", number)).isTrue();
    }

    @Test
    void aSharedLockKeepsOutOnlyThoseWhoWantItAlone() {
        holding(AdvisoryLock.CATALOG_TAXONOMY::acquireShared, () -> {
            assertThat(othersGet("pg_try_advisory_xact_lock_shared", TAXONOMY)).isTrue();
            assertThat(othersGet("pg_try_advisory_xact_lock", TAXONOMY)).isFalse();
        });
        assertThat(othersGet("pg_try_advisory_xact_lock", TAXONOMY)).isTrue();
    }

    @Test
    void aTextLocksItsHashAndNoOther() {
        holding(context -> AdvisoryLock.acquireFor(context, "platform.probe:1"), () -> {
            assertThat(othersGet("pg_try_advisory_xact_lock", "hashtextextended('platform.probe:1', 0)"))
                    .isFalse();
            assertThat(othersGet("pg_try_advisory_xact_lock", "hashtextextended('platform.probe:2', 0)"))
                    .isTrue();
        });
        assertThat(othersGet("pg_try_advisory_xact_lock", "hashtextextended('platform.probe:1', 0)"))
                .isTrue();
    }

    /** Such a lock would be gone before the next statement. */
    @Test
    void thereIsNoLockWithoutATransaction() {
        assertRefused(() -> AdvisoryLock.CATALOG_TAXONOMY.acquire(dsl));
        assertRefused(() -> AdvisoryLock.CATALOG_TAXONOMY.acquireShared(dsl));
        assertRefused(() -> AdvisoryLock.acquireFor(dsl, "platform.probe:1"));
    }

    private static void assertRefused(ThrowingCallable lock) {
        assertThatThrownBy(lock).isInstanceOf(IllegalStateException.class).hasMessageContaining("transaction");
    }

    private void holding(Consumer<DSLContext> lock, Runnable check) {
        tx.executeWithoutResult(status -> {
            lock.accept(dsl);
            check.run();
        });
    }

    private static boolean othersGet(String function, String key) {
        try (Connection connection =
                        DriverManager.getConnection(TestContainers.POSTGRES.getJdbcUrl(), "oks_app", "oks_app");
                Statement statement = connection.createStatement();
                ResultSet result = statement.executeQuery("select " + function + "(" + key + ")")) {
            result.next();
            return result.getBoolean(1);
        } catch (SQLException e) {
            throw new IllegalStateException(e);
        }
    }
}
