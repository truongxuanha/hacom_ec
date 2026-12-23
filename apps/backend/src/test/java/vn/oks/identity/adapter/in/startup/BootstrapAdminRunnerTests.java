package vn.oks.identity.adapter.in.startup;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.sql.SQLException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.context.ConfigurableApplicationContext;
import vn.oks.OksApplication;
import vn.oks.identity.application.command.BootstrapAdmin;
import vn.oks.identity.domain.IdentityErrorCode;
import vn.oks.identity.domain.UserId;
import vn.oks.shared.error.DomainException;
import vn.oks.shared.runtime.ApiRole;
import vn.oks.testsupport.FreshDatabase;
import vn.oks.testsupport.TestContainers;
import vn.oks.testsupport.WithoutTestClasses;

/**
 * Starts the whole application against a database of its own that has no data at all, and hands it the variables a
 * deployment would. The mapping of the variables, the lock, the transaction and the schema are all the real ones.
 */
@ExtendWith(OutputCaptureExtension.class)
class BootstrapAdminRunnerTests {

    private static final String PASSWORD = "correct horse battery";

    private FreshDatabase database;

    @BeforeEach
    void createDatabase() throws SQLException {
        database = FreshDatabase.create();
    }

    @Test
    void createsAdminFromEnvironmentOnEmptyDatabase() throws SQLException {
        try (ConfigurableApplicationContext ignored = start(variables("  Owner@OKS.vn ", PASSWORD, "Site Owner"))) {
            assertThat(database.query("select email from identity.users")).containsExactly("owner@oks.vn");
            assertThat(database.query("select display_name from identity.users"))
                    .containsExactly("Site Owner");
            assertThat(database.query("select password_change_required::text from identity.users"))
                    .containsExactly("true");
            assertThat(database.query("select enabled::text from identity.users"))
                    .containsExactly("true");
            assertThat(database.query("select role_code from identity.user_roles"))
                    .containsExactly("ADMINISTRATOR");
            // The password is stored hashed, and it is the one that was given.
            assertThat(database.query("select password_hash from identity.users"))
                    .singleElement()
                    .asString()
                    .startsWith("{argon2}")
                    .doesNotContain(PASSWORD);
            assertThat(database.query("select action || ' ' || actor_type from identity.audit_log"))
                    .containsExactly("identity.bootstrap-admin-created SYSTEM");
        }
    }

    /** The logs of a deployment are shipped to a log store: the address of an account does not belong in them. */
    @Test
    void theLogNamesTheNewAdministratorByIdAndNotByAddress(CapturedOutput output) throws SQLException {
        String address = "log.owner@oks.vn";

        try (ConfigurableApplicationContext ignored = start(variables(address, PASSWORD, "Owner"))) {
            String id = database.query("select id::text from identity.users").getFirst();
            assertThat(lineAbout(output, "first administrator"))
                    .contains(id)
                    .contains("was created")
                    .doesNotContain(address)
                    .doesNotContain("log.owner");
        }
    }

    @Test
    void theLogOfASettingThatIsIgnoredOrRefusedNeverHoldsTheAddress(CapturedOutput output) throws SQLException {
        try (ConfigurableApplicationContext ignored = start(variables("first@oks.vn", PASSWORD, "First"))) {
            assertThat(database.query("select count(*) from identity.users")).containsExactly("1");
        }

        // Users exist: the settings are ignored.
        try (ConfigurableApplicationContext ignored = start(variables("ignored.person@oks.vn", PASSWORD, "Second"))) {
            assertThat(lineAbout(output, "settings of the first administrator")).doesNotContain("ignored.person");
        }
        assertThat(output.getAll()).doesNotContain("ignored.person");

        // No users: a refused address and a refused password stop the start.
        FreshDatabase empty = FreshDatabase.create();
        database = empty;
        assertThatThrownBy(() -> start(variables("refused.person", PASSWORD, "Third")))
                .isInstanceOf(DomainException.class);
        assertThatThrownBy(() -> start(variables("weak.person@oks.vn", "tiny pw", "Fourth")))
                .isInstanceOf(DomainException.class);
        assertThat(output.getAll()).doesNotContain("refused.person").doesNotContain("weak.person");
    }

    @Test
    void aNameThatIsNotGivenIsAdministrator() throws SQLException {
        Map<String, String> variables = variables("owner@oks.vn", PASSWORD, "");

        try (ConfigurableApplicationContext ignored = start(variables)) {
            assertThat(database.query("select display_name from identity.users"))
                    .containsExactly("Administrator");
        }
    }

    /** What an env file does with {@code NAME="value"}. */
    @Test
    void quotesAroundTheValuesAreNotPartOfThem() throws SQLException {
        Map<String, String> variables = variables("\"owner@oks.vn\"", PASSWORD, "'Site Owner'");

        try (ConfigurableApplicationContext ignored = start(variables)) {
            assertThat(database.query("select email from identity.users")).containsExactly("owner@oks.vn");
            assertThat(database.query("select display_name from identity.users"))
                    .containsExactly("Site Owner");
        }
    }

    @Test
    void doesNothingWithoutBothVariables() throws SQLException {
        for (Map<String, String> variables : List.of(
                variables("owner@oks.vn", "", ""),
                variables("", PASSWORD, ""),
                variables("", "", ""),
                variables("   ", "   ", ""))) {
            try (ConfigurableApplicationContext ignored = start(variables)) {
                assertThat(database.query("select count(*) from identity.users"))
                        .containsExactly("0");
            }
        }
    }

    /** The variables stay set in a deployment: a start after the first one must leave the first administrator as it is. */
    @Test
    void doesNothingWhenUsersExist() throws SQLException {
        try (ConfigurableApplicationContext ignored = start(variables("first@oks.vn", PASSWORD, "First"))) {
            assertThat(database.query("select count(*) from identity.users")).containsExactly("1");
        }

        // Not even a password that would be refused, or an address that is none, makes a difference now.
        for (Map<String, String> variables : List.of(
                variables("second@oks.vn", PASSWORD, "Second"),
                variables("third@oks.vn", "short", "Third"),
                variables("not an address", PASSWORD, "Fourth"))) {
            try (ConfigurableApplicationContext ignored = start(variables)) {
                assertThat(database.query("select email from identity.users")).containsExactly("first@oks.vn");
                assertThat(
                                database.query(
                                        "select count(*) from identity.audit_log where action = 'identity.bootstrap-admin-created'"))
                        .containsExactly("1");
            }
        }
    }

    @Test
    void aWeakPasswordStopsTheStartWithoutRevealingIt() throws SQLException {
        Map<String, String> variables = variables("owner@oks.vn", "tiny pw", "Owner");

        assertThatThrownBy(() -> start(variables))
                .isInstanceOfSatisfying(
                        DomainException.class,
                        e -> assertThat(e.errorCode()).isEqualTo(IdentityErrorCode.WEAK_PASSWORD))
                .hasMessageNotContaining("tiny pw");

        assertThat(database.query("select count(*) from identity.users")).containsExactly("0");
    }

    @Test
    void anAddressThatIsNoAddressStopsTheStart() throws SQLException {
        Map<String, String> variables = variables("owner", PASSWORD, "Owner");

        assertThatThrownBy(() -> start(variables))
                .isInstanceOfSatisfying(
                        DomainException.class,
                        e -> assertThat(e.errorCode()).isEqualTo(IdentityErrorCode.INVALID_EMAIL));

        assertThat(database.query("select count(*) from identity.users")).containsExactly("0");
    }

    /** Several instances start together: the lock lets one make the administrator, and the others find it. */
    @Test
    void concurrentBootstrapCreatesSingleAdmin() throws Exception {
        try (ConfigurableApplicationContext context = start(Map.of());
                ExecutorService threads = Executors.newFixedThreadPool(2)) {
            BootstrapAdmin bootstrap = context.getBean(BootstrapAdmin.class);
            CyclicBarrier together = new CyclicBarrier(2);
            List<Future<Optional<UserId>>> results = new ArrayList<>();
            for (String email : List.of("one@oks.vn", "two@oks.vn")) {
                results.add(threads.submit(() -> {
                    together.await();
                    return bootstrap.execute(email, "Admin", PASSWORD);
                }));
            }

            List<Boolean> made = new ArrayList<>();
            for (Future<Optional<UserId>> result : results) {
                made.add(result.get().isPresent());
            }

            assertThat(made).containsExactlyInAnyOrder(true, false);
            assertThat(database.query("select count(*) from identity.users")).containsExactly("1");
            assertThat(
                            database.query(
                                    "select count(*) from identity.audit_log where action = 'identity.bootstrap-admin-created'"))
                    .containsExactly("1");
        }
    }

    /** The migrate role ends after the schema, and a worker has nobody to sign in: only the api bootstraps. */
    @Test
    void onlyTheApiRoleBootstraps() {
        assertThat(BootstrapAdminRunner.class.getAnnotation(ApiRole.class)).isNotNull();
    }

    /** The one line of the output that holds the text, which has to be there. */
    private static String lineAbout(CapturedOutput output, String text) {
        return output.getAll()
                .lines()
                .filter(line -> line.contains(text))
                .findFirst()
                .orElseThrow();
    }

    private static Map<String, String> variables(String email, String password, String name) {
        Map<String, String> variables = new LinkedHashMap<>();
        variables.put("OKS_BOOTSTRAP_ADMIN_EMAIL", email);
        variables.put("OKS_BOOTSTRAP_ADMIN_PASSWORD", password);
        variables.put("OKS_BOOTSTRAP_ADMIN_NAME", name);
        return variables;
    }

    /** The api role, as a deployment runs it, against the database of this test. */
    private ConfigurableApplicationContext start(Map<String, String> variables) {
        Map<String, String> settings = new LinkedHashMap<>();
        settings.put("spring.profiles.active", "api");
        settings.put("spring.datasource.url", database.jdbcUrl());
        settings.put("spring.datasource.username", "oks_app");
        settings.put("spring.datasource.password", "oks_app");
        settings.put("spring.flyway.user", "oks_migrator");
        settings.put("spring.flyway.password", "oks_migrator");
        // Tests apply the schema themselves; production api/worker only validate.
        settings.put("oks.platform.flyway.mode", "migrate");
        settings.put(
                "spring.data.redis.url",
                "redis://%s:%d".formatted(TestContainers.VALKEY.getHost(), TestContainers.VALKEY.getMappedPort(6379)));
        settings.put("jobrunr.dashboard.username", "test");
        settings.put("jobrunr.dashboard.password", "test");
        settings.put("server.port", "0");
        settings.put("management.server.port", "0");
        settings.putAll(variables);
        List<String> args = new ArrayList<>();
        settings.forEach((name, value) -> args.add("--" + name + "=" + value));
        return new SpringApplicationBuilder(OksApplication.class)
                .initializers(context ->
                        context.getBeanFactory().registerSingleton("withoutTestClasses", new WithoutTestClasses()))
                .run(args.toArray(String[]::new));
    }
}
