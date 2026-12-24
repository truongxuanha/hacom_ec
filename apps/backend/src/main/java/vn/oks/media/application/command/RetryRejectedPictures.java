package vn.oks.media.application.command;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import vn.oks.media.application.ProcessPicturesJob;
import vn.oks.media.application.port.out.PictureQueue;
import vn.oks.shared.jobs.BackgroundJobs;
import vn.oks.shared.runtime.WorkerRole;

/**
 * Tries the rejected pictures again, for when the reason is gone, such as a host that was not allowed.
 * <p>
 * Not transactional, because {@link PictureQueue#resetRejected} refuses that. Should the job get lost in between, the schedule
 * brings the next one.
 */
@Service
@WorkerRole
public class RetryRejectedPictures {

    private static final Logger log = LoggerFactory.getLogger(RetryRejectedPictures.class);

    private final PictureQueue queue;
    private final BackgroundJobs jobs;

    RetryRejectedPictures(PictureQueue queue, BackgroundJobs jobs) {
        this.queue = queue;
        this.jobs = jobs;
    }

    public void execute() {
        int pictures = queue.resetRejected();
        log.info("{} rejected pictures are tried again", pictures);
        if (pictures > 0) {
            jobs.enqueue(new ProcessPicturesJob());
        }
    }
}
