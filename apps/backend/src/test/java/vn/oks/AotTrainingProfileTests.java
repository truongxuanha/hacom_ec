package vn.oks;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.zaxxer.hikari.HikariDataSource;
import java.io.IOException;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.SocketTimeoutException;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.web.server.context.WebServerApplicationContext;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.core.env.Environment;
import vn.oks.testsupport.TestLogging;
import vn.oks.testsupport.WithoutTestClasses;

/**
 * The profile the image build starts the application with to train the JVM's AOT cache. There is no PostgreSQL, no
 * Valkey and no collector at that point of the build, and no variable is given, so the context has to refresh without
 * touching any of them.
 * <p>
 * Nothing here is started (no Testcontainers configuration is imported). Only the configuration files of the
 * application are read, not {@code classpath:/config/} of the tests, and test classes are kept out of the component
 * scan: what this starts is what the image starts.
 */
class AotTrainingProfileTests {

    private static final int HOW_LONG_TO_WAIT_FOR_A_CONNECTION_MS = 500;

    /** The socket accepts and never answers; without a limit a bean that did connect would wait forever, not fail. */
    private static final String GIVE_UP_AT_ONCE = "?loginTimeout=1&socketTimeout=1";

    /** Starting a context applies the logging configuration of the whole JVM; hand it back as it was. */
    @AfterAll
    static void releaseLoggingConfiguration() {
        TestLogging.reset();
    }

    @Test
    void contextRefreshesWithoutReachingDatabaseOrValkey() {
        // spring.context.exit is deliberately not set: it makes the JVM exit. The context is closed right after the
        // run.
        try (ConfigurableApplicationContext context = runTrainingProfile()) {
            assertThat(context.isActive()).isTrue();
            assertThat(context).isInstanceOf(WebServerApplicationContext.class);

            // A pool that has not handed out a connection has no MXBean: nothing opened a connection to the database.
            HikariDataSource dataSource = context.getBean(HikariDataSource.class);
            assertThat(dataSource.getHikariPoolMXBean()).isNull();

            // The worker role switches both on; the training profile, listed after it, has to win.
            Environment environment = context.getEnvironment();
            assertThat(environment.getProperty("jobrunr.dashboard.enabled", Boolean.class))
                    .isFalse();
            assertThat(environment.getProperty("jobrunr.background-job-server.enabled", Boolean.class))
                    .isFalse();
        }
    }

    /**
     * The pool alone proves little: a pool whose first connection failed has no MXBean either. Here the database
     * address points at a socket that is listening, so an attempt to connect to it, by any bean (the jOOQ dialect
     * lookup, Flyway, JobRunr's SQL storage provider), is seen.
     * <p>
     * Valkey cannot be held to the same: the cache invalidation listener subscribes from a thread of its own, on purpose,
     * and gives up quietly when nothing answers. That the context refreshes with nothing listening on the Valkey
     * address (the test above) is what the training run depends on.
     */
    @Test
    void neverConnectsToTheDatabaseItIsPointedAt() throws IOException {
        try (ServerSocket database = new ServerSocket(0, 50, InetAddress.getLoopbackAddress())) {
            try (ConfigurableApplicationContext context =
                    runTrainingProfile("--spring.datasource.url=jdbc:postgresql://127.0.0.1:" + database.getLocalPort()
                            + "/none" + GIVE_UP_AT_ONCE)) {
                assertThat(context.isActive()).isTrue();
            }

            // A TCP connection is complete once the system has queued it, so it can be taken from the queue after the
            // fact.
            database.setSoTimeout(HOW_LONG_TO_WAIT_FOR_A_CONNECTION_MS);
            assertThatThrownBy(() -> database.accept().close()).isInstanceOf(SocketTimeoutException.class);
        }
    }

    /** The roles and the profile in the order of the Dockerfile: the profile listed last wins. */
    private static ConfigurableApplicationContext runTrainingProfile(String... settings) {
        String[] arguments = new String[settings.length + 3];
        arguments[0] = "--spring.config.location=classpath:/";
        arguments[1] = "--server.port=0";
        arguments[2] = "--management.server.port=0";
        System.arraycopy(settings, 0, arguments, 3, settings.length);
        return new SpringApplicationBuilder(OksApplication.class)
                .profiles("api", "worker", "aot-training")
                .initializers(initializer ->
                        initializer.getBeanFactory().registerSingleton("withoutTestClasses", new WithoutTestClasses()))
                .run(arguments);
    }
}
