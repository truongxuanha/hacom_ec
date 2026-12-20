package vn.oks.fixtures;

import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.oks.shared.jobs.BackgroundJobs;

/** Stands in for a use case that asks for background work inside its transaction. */
@Profile("fixtures")
@Service
public class ProbeJobService {

    private final BackgroundJobs jobs;

    ProbeJobService(BackgroundJobs jobs) {
        this.jobs = jobs;
    }

    @Transactional
    public void enqueueAndCommit(String marker) {
        jobs.enqueue(new ProbeJob(marker));
    }

    @Transactional
    public void enqueueAndRollback(String marker) {
        jobs.enqueue(new ProbeJob(marker));
        throw new IllegalStateException("The business write fails after the job was enqueued");
    }
}
