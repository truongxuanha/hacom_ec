package vn.oks.platform.jobs;

import static org.jobrunr.scheduling.JobBuilder.aJob;

import java.time.ZoneId;
import org.jobrunr.scheduling.JobRequestScheduler;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;
import vn.oks.shared.jobs.BackgroundJob;
import vn.oks.shared.jobs.BackgroundJobs;

/**
 * The {@link BackgroundJobs} port on JobRunr.
 * <p>
 * {@code SUPPORTS} starts no transaction of its own, but makes a failure mark the caller's transaction rollback-only.
 * That is needed: when its insert fails, JobRunr rolls back the connection itself (the storage proxy only suppresses
 * commits), so a caller that caught the exception and committed would keep only what it wrote afterwards.
 */
@Component
class JobRunrBackgroundJobs implements BackgroundJobs {

    /** Schedules follow the shop's clock, not the server's. */
    private static final ZoneId ZONE = ZoneId.of("Asia/Ho_Chi_Minh");

    private final JobRequestScheduler scheduler;
    private final JsonMapper json;

    JobRunrBackgroundJobs(JobRequestScheduler scheduler, JsonMapper json) {
        this.scheduler = scheduler;
        this.json = json;
    }

    @Override
    @Transactional(propagation = Propagation.SUPPORTS)
    public void enqueue(BackgroundJob job) {
        scheduler.create(aJob().withName(job.getClass().getSimpleName()).withJobRequest(request(job)));
    }

    @Override
    @Transactional(propagation = Propagation.SUPPORTS)
    public void scheduleRecurring(String id, String cron, BackgroundJob job) {
        scheduler.scheduleRecurrently(id, cron, ZONE, request(job));
    }

    private DispatchJobRequest request(BackgroundJob job) {
        return new DispatchJobRequest(job.getClass().getName(), json.writeValueAsString(job));
    }
}
