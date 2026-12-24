package vn.oks.testsupport;

import java.nio.file.Files;
import java.nio.file.Path;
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
     * {@code oks_migrator} (owner) and {@code oks_app} (DML only). The script is found from the repository root, so it
     * does not matter whether the tests start in apps/backend or elsewhere (an IDE may use another working directory).
     */
    public static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer(
                    DockerImageName.parse("postgres:18-alpine"))
            .withDatabaseName("oks")
            .withCopyFileToContainer(
                    MountableFile.forHostPath(repositoryFile("infra/postgres/init/01-roles.sql")),
                    "/docker-entrypoint-initdb.d/01-roles.sql");

    /** Configured as production has to be: the sessions need the events of keys (runbook, section 5). */
    public static final GenericContainer<?> VALKEY = newValkey();

    static {
        POSTGRES.start();
        VALKEY.start();
    }

    private TestContainers() {}

    /**
     * A Valkey that is not started, set the way the server of a deployment is: the application does not set it, and the
     * indexed session repository needs {@code notify-keyspace-events} to have {@code E}, {@code g} and {@code x}.
     */
    public static GenericContainer<?> newValkey() {
        return new GenericContainer<>(DockerImageName.parse("valkey/valkey:9.2-alpine"))
                .withExposedPorts(6379)
                .withCommand("valkey-server", "--notify-keyspace-events", "Egx");
    }

    /** Walks up from the working directory until it finds a file of the repository, given by its path from the root. */
    static Path repositoryFile(String path) {
        Path start = Path.of("").toAbsolutePath();
        for (Path dir = start; dir != null; dir = dir.getParent()) {
            Path file = dir.resolve(path);
            if (Files.isRegularFile(file)) {
                return file;
            }
        }
        throw new IllegalStateException(path + " not found in " + start
                + " or any parent directory; run the tests from inside the repository checkout");
    }
}
