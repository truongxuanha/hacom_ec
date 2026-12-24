package vn.oks.platform.persistence;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import vn.oks.TestcontainersConfiguration;
import vn.oks.testsupport.FixtureTables;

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
        FixtureTables.execAsMigrator("create table platform.privilege_probe(id int primary key)");
        try {
            jdbc.update("insert into platform.privilege_probe values (1)");
            assertThat(jdbc.queryForObject("select count(*) from platform.privilege_probe", Integer.class))
                    .isOne();
        } finally {
            FixtureTables.execAsMigrator("drop table platform.privilege_probe");
        }
    }

    @Test
    void foundationSchemasExist() {
        assertThat(jdbc.queryForList("select schema_name from information_schema.schemata", String.class))
                .contains("platform", "identity", "routing", "catalog", "media", "jobrunr");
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
}
