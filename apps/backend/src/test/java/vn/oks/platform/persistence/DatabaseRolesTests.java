package vn.oks.platform.persistence;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.sql.Statement;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import vn.oks.TestcontainersConfiguration;
import vn.oks.testsupport.TestContainers;

/**
 * The app role may only run DML; the migrator owns the schemas and creates every table.
 */
@SpringBootTest
@ActiveProfiles("api")
@Import(TestcontainersConfiguration.class)
class DatabaseRolesTests {

    @Autowired
    private JdbcTemplate jdbc;

    @Test
    void appRoleCannotCreateTables() {
        assertThatThrownBy(() -> jdbc.execute("create table platform.should_fail(id int)"))
                .hasMessageContaining("permission denied");
    }

    @Test
    void appRoleCanWriteTablesCreatedByMigrator() {
        asMigrator("create table platform.privilege_probe(id int primary key)");
        try {
            jdbc.update("insert into platform.privilege_probe values (1)");
            assertThat(jdbc.queryForObject("select count(*) from platform.privilege_probe", Integer.class))
                    .isOne();
        } finally {
            asMigrator("drop table platform.privilege_probe");
        }
    }

    @Test
    void foundationSchemasExist() {
        assertThat(jdbc.queryForList("select schema_name from information_schema.schemata", String.class))
                .contains("platform", "identity", "jobrunr");
    }

    @Test
    void flywayHistoryLivesInPlatformSchema() {
        assertThat(jdbc.queryForObject("select count(*) from platform.flyway_schema_history", Integer.class))
                .isPositive();
    }

    @Test
    void trigramExtensionInstalled() {
        assertThat(jdbc.queryForObject("select count(*) from pg_extension where extname = 'pg_trgm'", Integer.class))
                .isOne();
    }

    @Test
    void trigramFunctionsResolveForAppRoleWithoutSchemaQualification() {
        // The extension must sit in a schema on the app role's default search_path (public), not in a module schema.
        assertThat(jdbc.queryForObject("select similarity('oks', 'oks')", Double.class))
                .isEqualTo(1.0);
        assertThat(jdbc.queryForObject("select 'oks' % 'oks'", Boolean.class)).isTrue();
    }

    /** Runs DDL on a separate connection as the migrator, the way a deployment would. */
    private static void asMigrator(String sql) {
        try (Connection connection = DriverManager.getConnection(
                        TestContainers.POSTGRES.getJdbcUrl(), "oks_migrator", "oks_migrator");
                Statement statement = connection.createStatement()) {
            statement.execute(sql);
        } catch (SQLException e) {
            throw new IllegalStateException("Migrator statement failed: " + sql, e);
        }
    }
}
