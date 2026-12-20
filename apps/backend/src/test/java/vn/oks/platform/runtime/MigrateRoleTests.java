package vn.oks.platform.runtime;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.exception.FlywayValidateException;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.context.TypeExcludeFilter;
import org.springframework.boot.web.server.context.WebServerApplicationContext;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.core.type.classreading.MetadataReader;
import org.springframework.core.type.classreading.MetadataReaderFactory;
import vn.oks.OksApplication;
import vn.oks.testsupport.TestContainers;
import vn.oks.testsupport.TestLogging;

/**
 * Starts the whole application the way a deployment does, each time against its own empty database: the
 * {@code migrate} role applies the schema and exits, the api and worker roles in {@code prod} only validate it.
 * <p>
 * Only the configuration files of the application are read (not {@code classpath:/config/} of the tests), and test
 * classes are kept out of the component scan, so a variable a role needs cannot be supplied by accident.
 */
class MigrateRoleTests {

    private static final int NOT_CALLED = -1;

    private final AtomicInteger exitCode = new AtomicInteger(NOT_CALLED);
    private String database = "";

    /** The prod contexts log as ECS; without this, classes that run later would inherit that format. */
    @AfterAll
    static void releaseLoggingConfiguration() {
        TestLogging.reset();
    }

    @BeforeEach
    void createDatabase() throws SQLException {
        database = "migrate_" + UUID.randomUUID().toString().replace("-", "");
        try (Connection connection = superuserConnection("postgres");
                Statement statement = connection.createStatement()) {
            statement.execute("create database " + database + " owner oks_migrator");
        }
    }

    /** With or without prod, in either order: the role that migrates must never end up only validating. */
    @ParameterizedTest
    @ValueSource(strings = {"migrate", "prod,migrate", "migrate,prod"})
    void migrateRoleAppliesMigrationsAndExitsWithZero(String profiles) throws SQLException {
        ConfigurableApplicationContext context = runApp(profiles, migratorCredentials());

        assertThat(exitCode).hasValue(0);
        assertThat(context.isActive()).isFalse();
        assertThat(context).isNotInstanceOf(WebServerApplicationContext.class);
        assertThat(tablesIn("jobrunr")).contains("jobrunr_jobs");
        assertThat(tablesIn("platform")).contains("idempotency_keys");
    }

    @ParameterizedTest
    @ValueSource(strings = {"prod,api", "prod,worker"})
    void apiAndWorkerRefuseToStartWhenSchemaIsBehind(String profiles) throws SQLException {
        // The jobrunr migration is missing.
        migrateWithLocations("classpath:db/migration/platform");

        assertThatThrownBy(() -> runApp(profiles, appSettings())).hasRootCauseInstanceOf(FlywayValidateException.class);

        assertThat(tablesIn("jobrunr")).isEmpty();
    }

    /** The other half of the refusal: validating needs no more than what oks_app has. */
    @Test
    void apiStartsAsTheAppUserOnceTheSchemaIsMigrated() {
        runApp("migrate", migratorCredentials());

        try (ConfigurableApplicationContext context = runApp("prod,api", appSettings())) {
            assertThat(context.isActive()).isTrue();
            assertThat(context.getEnvironment().getProperty("oks.platform.flyway.mode"))
                    .isEqualTo("validate");
            assertThat(context.getEnvironment().getProperty("spring.flyway.user"))
                    .isNull();
        }
    }

    @Test
    void appRoleCannotRunDdlEvenInMigrateDatabase() throws SQLException {
        runApp("migrate", migratorCredentials());

        try (Connection connection = DriverManager.getConnection(jdbcUrl(database), "oks_app", "oks_app");
                Statement statement = connection.createStatement()) {
            for (String schema : List.of("platform", "identity", "jobrunr", "public")) {
                assertThatThrownBy(() -> statement.execute("create table " + schema + ".should_fail(id int)"))
                        .hasMessageContaining("permission denied");
            }
            assertThatThrownBy(() -> statement.execute("create schema should_fail"))
                    .hasMessageContaining("permission denied");
        }
    }

    private ConfigurableApplicationContext runApp(String profiles, Map<String, String> settings) {
        List<String> args = new ArrayList<>();
        args.add("--spring.config.location=classpath:/");
        args.add("--spring.profiles.active=" + profiles);
        settings.forEach((name, value) -> args.add("--" + name + "=" + value));
        Exiter exiter = exitCode::set;
        return new SpringApplicationBuilder(OksApplication.class)
                .initializers(context -> {
                    context.getBeanFactory().registerSingleton("withoutTestClasses", new WithoutTestClasses());
                    context.getBeanFactory().registerSingleton("capturingExiter", exiter);
                })
                .run(args.toArray(String[]::new));
    }

    /** Everything the migrate role is given. */
    private Map<String, String> migratorCredentials() {
        return Map.of(
                "DB_URL", jdbcUrl(database),
                "DB_MIGRATOR_USERNAME", "oks_migrator",
                "DB_MIGRATOR_PASSWORD", "oks_migrator");
    }

    /** Every variable prod requires of api and worker, plus what keeps a test run quiet and off fixed ports. */
    private Map<String, String> appSettings() {
        Map<String, String> settings = new LinkedHashMap<>();
        settings.put("DB_URL", jdbcUrl(database));
        settings.put("DB_USERNAME", "oks_app");
        settings.put("DB_PASSWORD", "oks_app");
        settings.put(
                "VALKEY_URL",
                "redis://%s:%d".formatted(TestContainers.VALKEY.getHost(), TestContainers.VALKEY.getMappedPort(6379)));
        settings.put("OTEL_TRACES_URL", "http://localhost:4318/v1/traces");
        settings.put("OTEL_METRICS_URL", "http://localhost:4318/v1/metrics");
        settings.put("JOBRUNR_DASHBOARD_USERNAME", "test");
        settings.put("JOBRUNR_DASHBOARD_PASSWORD", "test");
        settings.put("management.tracing.export.enabled", "false");
        settings.put("management.otlp.metrics.export.enabled", "false");
        settings.put("server.port", "0");
        settings.put("management.server.port", "0");
        settings.put("spring.session.data.redis.cleanup-cron", "-");
        settings.put("jobrunr.background-job-server.enabled", "false");
        settings.put("jobrunr.dashboard.enabled", "false");
        return settings;
    }

    private void migrateWithLocations(String... locations) {
        Flyway.configure()
                .dataSource(jdbcUrl(database), "oks_migrator", "oks_migrator")
                .locations(locations)
                .defaultSchema("platform")
                .schemas("platform", "identity", "jobrunr")
                .placeholders(Map.of("app_role", "oks_app"))
                .load()
                .migrate();
    }

    private List<String> tablesIn(String schema) throws SQLException {
        try (Connection connection = superuserConnection(database);
                Statement statement = connection.createStatement();
                ResultSet result = statement.executeQuery(
                        "select table_name from information_schema.tables where table_schema = '" + schema + "'")) {
            List<String> tables = new ArrayList<>();
            while (result.next()) {
                tables.add(result.getString(1));
            }
            return tables;
        }
    }

    private static Connection superuserConnection(String database) throws SQLException {
        return DriverManager.getConnection(
                jdbcUrl(database), TestContainers.POSTGRES.getUsername(), TestContainers.POSTGRES.getPassword());
    }

    private static String jdbcUrl(String database) {
        return "jdbc:postgresql://" + TestContainers.POSTGRES.getHost() + ":"
                + TestContainers.POSTGRES.getMappedPort(5432) + "/" + database;
    }

    /** {@code @SpringBootTest} does this itself; a plain {@code SpringApplication} would scan the test classes too. */
    private static final class WithoutTestClasses extends TypeExcludeFilter {

        @Override
        public boolean match(MetadataReader reader, MetadataReaderFactory factory) {
            try {
                return reader.getResource().getURL().getPath().contains("/test-classes/");
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        }

        @Override
        public boolean equals(@Nullable Object other) {
            return other instanceof WithoutTestClasses;
        }

        @Override
        public int hashCode() {
            return WithoutTestClasses.class.hashCode();
        }
    }
}
