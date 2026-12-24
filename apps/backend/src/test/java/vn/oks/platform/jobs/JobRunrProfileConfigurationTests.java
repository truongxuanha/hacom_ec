package vn.oks.platform.jobs;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import org.junit.jupiter.api.Test;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.boot.test.context.ConfigDataApplicationContextInitializer;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.core.env.PropertySource;
import org.springframework.core.io.ClassPathResource;

/** What the configuration files say about jobs. Tests switch the job server off, so nothing else reads these values. */
class JobRunrProfileConfigurationTests {

    private final ApplicationContextRunner runner =
            new ApplicationContextRunner().withInitializer(new ConfigDataApplicationContextInitializer());

    @Test
    void workerRoleRunsTheJobServerAndTheDashboard() throws IOException {
        // The file itself: under the same name, config/ on the test classpath would override it.
        PropertySource<?> worker = new YamlPropertySourceLoader()
                .load("worker", new ClassPathResource("application-worker.yml"))
                .getFirst();

        assertThat(worker.getProperty("jobrunr.background-job-server.enabled")).isEqualTo(true);
        assertThat(worker.getProperty("jobrunr.dashboard.enabled")).isEqualTo(true);
        assertThat(worker.getProperty("jobrunr.dashboard.username")).isEqualTo("${JOBRUNR_DASHBOARD_USERNAME}");
        assertThat(worker.getProperty("jobrunr.dashboard.password")).isEqualTo("${JOBRUNR_DASHBOARD_PASSWORD}");
    }

    /** Pages are to be fresh about 5 seconds after an edit (spec of the product page), and JobRunr looks every 15 by itself. */
    @Test
    void workerLooksForJobsAsOftenAsJobRunrAllows() {
        runner.withPropertyValues("spring.profiles.active=prod,worker")
                .run(context -> assertThat(context.getEnvironment()
                                .getProperty("jobrunr.background-job-server.poll-interval-in-seconds"))
                        .isEqualTo("5"));
    }

    /** Each running job may hold a DB connection, and the pool has 10 (DB_POOL_SIZE). */
    @Test
    void workerCountComesFromTheEnvironmentAndDefaultsToFive() {
        String property = "jobrunr.background-job-server.worker-count";
        runner.withPropertyValues("spring.profiles.active=prod,worker")
                .run(context -> assertThat(context.getEnvironment().getProperty(property))
                        .isEqualTo("5"));
        runner.withPropertyValues("spring.profiles.active=prod,worker", "JOBRUNR_WORKER_COUNT=8")
                .run(context -> assertThat(context.getEnvironment().getProperty(property))
                        .isEqualTo("8"));
    }

    @Test
    void jobRunrNeverCreatesItsOwnTables() {
        runner.withPropertyValues("spring.profiles.active=prod,api").run(context -> {
            var environment = context.getEnvironment();
            assertThat(environment.getProperty("jobrunr.database.skip-create")).isEqualTo("true");
            assertThat(environment.getProperty("jobrunr.background-job-server.enabled"))
                    .isNull();
            assertThat(environment.getProperty("jobrunr.dashboard.enabled")).isNull();
        });
    }

    /** The default profiles list worker after local, so worker's settings win: local can only supply the variables. */
    @Test
    void localDevelopmentLogsInToTheDashboardAsAdmin() {
        runner.withPropertyValues("spring.profiles.active=local,api,worker").run(context -> {
            var environment = context.getEnvironment();
            assertThat(environment.getProperty("jobrunr.dashboard.username")).isEqualTo("admin");
            assertThat(environment.getProperty("jobrunr.dashboard.password")).isEqualTo("admin");
        });
    }
}
