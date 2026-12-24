package vn.oks.testsupport;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * A database of its own on the shared PostgreSQL, empty and owned by the migrator like the real one, for the tests that
 * need to start from no data at all.
 */
public final class FreshDatabase {

    private final String name;

    private FreshDatabase(String name) {
        this.name = name;
    }

    public static FreshDatabase create() throws SQLException {
        String name = "fresh_" + UUID.randomUUID().toString().replace("-", "");
        try (Connection connection = superuser("postgres");
                Statement statement = connection.createStatement()) {
            statement.execute("create database " + name + " owner oks_migrator");
        }
        return new FreshDatabase(name);
    }

    public String jdbcUrl() {
        return jdbcUrl(name);
    }

    /** The first column of each row of a query, as the superuser sees it. */
    public List<String> query(String sql) throws SQLException {
        try (Connection connection = superuser(name);
                Statement statement = connection.createStatement();
                ResultSet result = statement.executeQuery(sql)) {
            List<String> values = new ArrayList<>();
            while (result.next()) {
                values.add(result.getString(1));
            }
            return values;
        }
    }

    /** As the superuser, for a transaction that gets in the way of the application. */
    public Connection connect() throws SQLException {
        return superuser(name);
    }

    private static Connection superuser(String database) throws SQLException {
        return DriverManager.getConnection(
                jdbcUrl(database), TestContainers.POSTGRES.getUsername(), TestContainers.POSTGRES.getPassword());
    }

    private static String jdbcUrl(String database) {
        return "jdbc:postgresql://" + TestContainers.POSTGRES.getHost() + ":"
                + TestContainers.POSTGRES.getMappedPort(5432) + "/" + database;
    }
}
