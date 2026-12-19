package vn.oks.platform.persistence;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.Map;
import java.util.UUID;
import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.exception.FlywayValidateException;
import org.junit.jupiter.api.Test;
import vn.oks.platform.persistence.OksFlywayProperties.Mode;
import vn.oks.testsupport.TestContainers;

/**
 * Exercises the two Flyway modes against a fresh database per test, without starting Spring.
 * {@code migrate} is what the migrate role and local development use; {@code validate} is what api and worker use.
 */
class FlywayModeTests {

    private static final String MAIN_LOCATION = "classpath:db/migration";
    private static final String PROBE_LOCATION = "classpath:db/flyway-mode-probe";

    @Test
    void migrateModeAppliesPendingMigrations() throws SQLException {
        String database = createDatabase();

        FlywayModeConfiguration.strategyFor(Mode.MIGRATE).migrate(flyway(database, MAIN_LOCATION, PROBE_LOCATION));

        assertThat(tableExists(database, "platform", "flyway_mode_probe")).isTrue();
    }

    @Test
    void validateModeFailsWhenSchemaIsBehind() throws SQLException {
        String database = createDatabase();
        flyway(database, MAIN_LOCATION).migrate();
        Flyway codeAheadOfSchema = flyway(database, MAIN_LOCATION, PROBE_LOCATION);

        assertThatThrownBy(
                        () -> FlywayModeConfiguration.strategyFor(Mode.VALIDATE).migrate(codeAheadOfSchema))
                .isInstanceOf(FlywayValidateException.class);
        assertThat(tableExists(database, "platform", "flyway_mode_probe")).isFalse();
    }

    private static Flyway flyway(String database, String... locations) {
        return Flyway.configure()
                .dataSource(jdbcUrl(database), "oks_migrator", "oks_migrator")
                .locations(locations)
                .defaultSchema("platform")
                .schemas("platform", "identity", "jobrunr")
                .placeholders(Map.of("app_role", "oks_app"))
                .load();
    }

    /** Creates an empty database owned by the migrator, the same way the dev bootstrap script does. */
    private static String createDatabase() throws SQLException {
        String database = "flyway_mode_" + UUID.randomUUID().toString().replace("-", "");
        try (Connection connection = superuserConnection("postgres");
                Statement statement = connection.createStatement()) {
            statement.execute("create database " + database + " owner oks_migrator");
        }
        return database;
    }

    private static boolean tableExists(String database, String schema, String table) throws SQLException {
        try (Connection connection = superuserConnection(database);
                Statement statement = connection.createStatement();
                ResultSet result = statement.executeQuery("select count(*) from information_schema.tables"
                        + " where table_schema = '" + schema + "' and table_name = '" + table + "'")) {
            result.next();
            return result.getInt(1) == 1;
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
}
