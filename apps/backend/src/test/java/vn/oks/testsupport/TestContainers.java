package vn.oks.testsupport;

import org.testcontainers.containers.GenericContainer;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;
import org.testcontainers.utility.MountableFile;

/**
 * Backing services shared by every test in the JVM. Both containers start once, when this class is first used,
 * and are removed by Testcontainers (Ryuk) when the JVM exits.
 */
public final class TestContainers {

    /**
     * PostgreSQL with the same bootstrap script as the dev compose file, so tests see the same roles:
     * {@code oks_migrator} (owner) and {@code oks_app} (DML only). The script path is relative to apps/backend.
     */
    public static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer(
                    DockerImageName.parse("postgres:18-alpine"))
            .withDatabaseName("oks")
            .withCopyFileToContainer(
                    MountableFile.forHostPath("../../infra/postgres/init/01-roles.sql"),
                    "/docker-entrypoint-initdb.d/01-roles.sql");

    public static final GenericContainer<?> VALKEY =
            new GenericContainer<>(DockerImageName.parse("valkey/valkey:9.2-alpine")).withExposedPorts(6379);

    static {
        POSTGRES.start();
        VALKEY.start();
    }

    private TestContainers() {}
}
