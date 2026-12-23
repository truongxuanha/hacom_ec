package vn.oks.platform.jobs;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;

import java.io.IOException;
import java.net.ServerSocket;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse.BodyHandlers;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Base64;
import java.util.Objects;
import org.jobrunr.server.BackgroundJobServer;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.UnexpectedRollbackException;
import org.springframework.transaction.support.TransactionTemplate;
import vn.oks.TestcontainersConfiguration;
import vn.oks.fixtures.ProbeJob;
import vn.oks.fixtures.ProbeJobService;
import vn.oks.shared.jobs.BackgroundJobs;
import vn.oks.testsupport.FixtureTables;

/**
 * A job belongs to the transaction of the business write, and the worker role runs it. This is the one test class with a
 * running job server and dashboard (they are off elsewhere, see config/application-worker.yml); its context is closed
 * afterwards, so the server does not go on taking the jobs of later test classes.
 */
@SpringBootTest(
        properties = {
            "jobrunr.background-job-server.enabled=true",
            "jobrunr.background-job-server.poll-interval-in-seconds=5",
            "jobrunr.dashboard.enabled=true"
        })
@Import(TestcontainersConfiguration.class)
@ActiveProfiles({"api", "worker", "fixtures"})
@DirtiesContext
class TransactionalEnqueueTests {

    private static final int DASHBOARD_PORT = freePort();

    @Autowired
    private ProbeJobService service;

    @Autowired
    private BackgroundJobs jobs;

    @Autowired
    private TransactionTemplate transaction;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private ApplicationContext context;

    @DynamicPropertySource
    static void dashboardPort(DynamicPropertyRegistry registry) {
        registry.add("jobrunr.dashboard.port", () -> DASHBOARD_PORT);
    }

    /** Runs before the context starts, so that the schedule found later was registered by this context's startup. */
    @BeforeAll
    static void forgetSchedulesOfEarlierContexts() {
        FixtureTables.execAsMigrator("do $$ begin if to_regclass('jobrunr.jobrunr_recurring_jobs') is not null then "
                + "delete from jobrunr.jobrunr_recurring_jobs; end if; end $$");
    }

    @BeforeEach
    void probeTable() {
        FixtureTables.execAsMigrator("create table if not exists platform.job_probe(marker text primary key)");
        FixtureTables.execAsMigrator("create table if not exists platform.job_business_probe(marker text primary key)");
    }

    @Test
    void committedTransactionKeepsBothTheWriteAndItsJob() {
        service.writeAndEnqueueAndCommit("both-commit");

        assertThat(businessRowExists("both-commit")).isTrue();
        assertThat(jobsMentioning("both-commit")).isOne();
    }

    @Test
    void rolledBackTransactionKeepsNeitherTheWriteNorItsJob() {
        assertThatThrownBy(() -> service.writeAndEnqueueAndRollback("both-rollback"))
                .isInstanceOf(IllegalStateException.class);

        assertThat(businessRowExists("both-rollback")).isFalse();
        assertThat(jobsMentioning("both-rollback")).isZero();
    }

    @Test
    void committedEnqueueIsProcessedByWorker() {
        service.enqueueAndCommit("commit-1");

        await().atMost(Duration.ofSeconds(30)).until(() -> probeExists("commit-1"));
    }

    @Test
    void rolledBackEnqueueLeavesNoJob() {
        assertThatThrownBy(() -> service.enqueueAndRollback("rollback-1")).isInstanceOf(IllegalStateException.class);

        assertThat(jobsMentioning("rollback-1")).isZero();
    }

    /** JobRunr rolls the connection back itself when its insert fails; committing the rest would lose half the work. */
    @Test
    void failedEnqueueCannotBeSwallowed() {
        FixtureTables.execAsMigrator("revoke insert on jobrunr.jobrunr_jobs from oks_app");
        try {
            assertThatThrownBy(() -> transaction.executeWithoutResult(status -> {
                        assertThatThrownBy(() -> jobs.enqueue(new ProbeJob("swallowed")))
                                .isInstanceOf(RuntimeException.class);
                        jdbc.update("insert into platform.job_probe(marker) values ('after-failure')");
                    }))
                    .isInstanceOf(UnexpectedRollbackException.class);
        } finally {
            FixtureTables.execAsMigrator("grant insert on jobrunr.jobrunr_jobs to oks_app");
        }

        assertThat(probeExists("after-failure")).isFalse();
    }

    @Test
    void recurringCleanupIsRegisteredInVietnamTime() {
        assertThat(jdbc.queryForObject(
                        "select jobasjson from jobrunr.jobrunr_recurring_jobs where id = 'platform.idempotency-cleanup'",
                        String.class))
                .contains("\"zoneId\":\"Asia/Ho_Chi_Minh\"");
    }

    @Test
    void jobServerRunsFiveJobsAtATimeUnlessToldOtherwise() {
        assertThat(context.getBean(BackgroundJobServer.class).getServerStatus().getWorkerPoolSize())
                .isEqualTo(5);
    }

    @Test
    void dashboardAsksForCredentials() throws IOException, InterruptedException {
        assertThat(dashboardStatus(null)).isEqualTo(401);
        assertThat(dashboardStatus("test:test")).isEqualTo(200);
    }

    private static int dashboardStatus(@Nullable String credentials) throws IOException, InterruptedException {
        var request = HttpRequest.newBuilder(URI.create("http://localhost:" + DASHBOARD_PORT + "/api/servers"));
        if (credentials != null) {
            request.header(
                    "Authorization",
                    "Basic " + Base64.getEncoder().encodeToString(credentials.getBytes(StandardCharsets.UTF_8)));
        }
        try (HttpClient client = HttpClient.newHttpClient()) {
            return client.send(request.build(), BodyHandlers.discarding()).statusCode();
        }
    }

    private boolean businessRowExists(String marker) {
        String sql = "select count(*) from platform.job_business_probe where marker = ?";
        return Objects.equals(jdbc.queryForObject(sql, Integer.class, marker), 1);
    }

    private boolean probeExists(String marker) {
        String sql = "select count(*) from platform.job_probe where marker = ?";
        return Objects.equals(jdbc.queryForObject(sql, Integer.class, marker), 1);
    }

    private int jobsMentioning(String marker) {
        String sql = "select count(*) from jobrunr.jobrunr_jobs where jobasjson like ?";
        return Objects.requireNonNull(jdbc.queryForObject(sql, Integer.class, "%" + marker + "%"));
    }

    private static int freePort() {
        try (ServerSocket socket = new ServerSocket(0)) {
            return socket.getLocalPort();
        } catch (IOException e) {
            throw new IllegalStateException("No free port for the dashboard", e);
        }
    }
}
