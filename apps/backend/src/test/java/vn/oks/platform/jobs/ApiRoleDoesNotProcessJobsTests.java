package vn.oks.platform.jobs;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import java.time.Duration;
import java.util.Objects;
import org.jobrunr.dashboard.JobRunrDashboardWebServer;
import org.jobrunr.server.BackgroundJobServer;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import vn.oks.TestcontainersConfiguration;
import vn.oks.fixtures.ProbeJobService;
import vn.oks.testsupport.FixtureTables;

/** A process with only the api role stores jobs and leaves them to a worker. */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
@ActiveProfiles({"api", "fixtures"})
class ApiRoleDoesNotProcessJobsTests {

    @Autowired
    private ProbeJobService service;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private ApplicationContext context;

    @BeforeEach
    void probeTable() {
        FixtureTables.execAsMigrator("create table if not exists platform.job_probe(marker text primary key)");
    }

    @Test
    void apiOnlyProcessDoesNotRunJobs() {
        assertThat(context.getBeanProvider(BackgroundJobServer.class).getIfAvailable())
                .isNull();
        assertThat(context.getBeanProvider(JobRunrDashboardWebServer.class).getIfAvailable())
                .isNull();

        service.enqueueAndCommit("api-only");

        await().during(Duration.ofSeconds(10))
                .atMost(Duration.ofSeconds(12))
                .until(() -> Objects.equals(jobState("api-only"), "ENQUEUED"));
        assertThat(jdbc.queryForObject(
                        "select count(*) from platform.job_probe where marker = 'api-only'", Integer.class))
                .isZero();
    }

    private @Nullable String jobState(String marker) {
        return jdbc.queryForObject(
                "select state from jobrunr.jobrunr_jobs where jobasjson like ?", String.class, "%" + marker + "%");
    }
}
