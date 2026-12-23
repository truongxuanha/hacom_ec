package vn.oks.platform.jobs;

import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;
import vn.oks.platform.idempotency.IdempotencyCleanupJob;
import vn.oks.shared.jobs.BackgroundJobs;
import vn.oks.shared.runtime.WorkerRole;

/**
 * Registers the platform's recurring jobs when a worker starts. JobRunr runs each on one worker only, which
 * {@code @Scheduled} would not.
 */
@Component
@WorkerRole
class RecurringJobsRegistrar implements ApplicationRunner {

    private static final String HOURLY = "0 * * * *";

    private final BackgroundJobs jobs;

    RecurringJobsRegistrar(BackgroundJobs jobs) {
        this.jobs = jobs;
    }

    @Override
    public void run(ApplicationArguments args) {
        jobs.scheduleRecurring("platform.idempotency-cleanup", HOURLY, new IdempotencyCleanupJob());
    }
}
