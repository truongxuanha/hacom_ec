package vn.oks.media.adapter.in.startup;

import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;
import vn.oks.media.MediaProperties;
import vn.oks.media.application.ProcessPicturesJob;
import vn.oks.media.application.command.RetryRejectedPictures;
import vn.oks.shared.jobs.BackgroundJobs;
import vn.oks.shared.runtime.WorkerRole;

/**
 * Schedules the work on the queue of pictures. New pictures bring a job of their own; the schedule is for those that are to be
 * tried again, and for whatever a worker that stopped has left behind.
 */
@Component
@WorkerRole
class MediaStartup implements ApplicationRunner {

    private static final String EVERY_FIVE_MINUTES = "*/5 * * * *";

    private final MediaProperties properties;
    private final BackgroundJobs jobs;
    private final RetryRejectedPictures retryRejected;

    MediaStartup(MediaProperties properties, BackgroundJobs jobs, RetryRejectedPictures retryRejected) {
        this.properties = properties;
        this.jobs = jobs;
        this.retryRejected = retryRejected;
    }

    @Override
    public void run(ApplicationArguments args) {
        jobs.scheduleRecurring("media.process-pictures", EVERY_FIVE_MINUTES, new ProcessPicturesJob());
        // A schedule waits while its last job is not done. A worker of a version without these jobs may have failed
        // one, which is then tried again for hours. With an empty queue this one ends at once.
        jobs.enqueue(new ProcessPicturesJob());
        if (properties.retryRejected()) {
            retryRejected.execute();
        }
    }
}
