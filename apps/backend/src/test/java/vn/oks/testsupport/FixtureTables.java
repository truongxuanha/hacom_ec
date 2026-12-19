package vn.oks.testsupport;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.sql.Statement;

/**
 * Creates tables that exist only for a test. They are never part of the main migrations; the app role (which
 * cannot run DDL) gets DML on them through the default privileges the migrator grants.
 */
public final class FixtureTables {

    private FixtureTables() {}

    /**
     * Runs a statement on its own connection as {@code oks_migrator}, the way a deployment applies DDL.
     * <p>
     * Call it after the Spring context has started when the statement touches a module schema: those schemas are
     * created by Flyway when the context starts, so a {@code @BeforeAll} method would run too early.
     */
    public static void execAsMigrator(String sql) {
        try (Connection connection = DriverManager.getConnection(
                        TestContainers.POSTGRES.getJdbcUrl(), "oks_migrator", "oks_migrator");
                Statement statement = connection.createStatement()) {
            statement.execute(sql);
        } catch (SQLException e) {
            throw new IllegalStateException("Migrator statement failed: " + sql, e);
        }
    }
}
