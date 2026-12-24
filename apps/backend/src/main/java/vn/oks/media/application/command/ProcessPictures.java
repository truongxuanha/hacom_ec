package vn.oks.media.application.command;

import java.io.IOException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.event.Level;
import org.springframework.stereotype.Service;
import vn.oks.media.application.ClaimedSource;
import vn.oks.media.application.ProcessPicturesJob;
import vn.oks.media.application.RejectedPicture;
import vn.oks.media.application.UnavailableService;
import vn.oks.media.application.port.out.PictureQueue;
import vn.oks.media.application.port.out.PictureRenderer;
import vn.oks.media.application.port.out.PictureSource;
import vn.oks.media.application.port.out.PictureStore;
import vn.oks.shared.jobs.BackgroundJobs;
import vn.oks.shared.runtime.WorkerRole;

/**
 * One pass of a worker over the queue of pictures. Several can run at once, in one process or many: the queue decides how many
 * pictures are worked on.
 * <p>
 * Pictures are announced at the end of a pass, so that the pages of a product with five of them are built once and not five
 * times. While somebody else is still at work it is left to them. Nothing is forgotten by that: each worker asks whether others
 * are at work when its own pictures are done and committed, so the last one to ask sees nobody. What a worker that was killed
 * leaves behind is announced by a later pass.
 * <p>
 * Not transactional, on purpose: it waits for other servers and must not hold a database connection meanwhile.
 */
@Service
@WorkerRole
public class ProcessPictures {

    /** Looked at between two pictures. Then the pages of those that are ready do not have to wait for thousands of others. */
    private static final Duration LIMIT = Duration.ofSeconds(30);

    private static final Logger log = LoggerFactory.getLogger(ProcessPictures.class);

    private final PictureSource source;
    private final PictureStore store;
    private final PictureRenderer renderer;
    private final PictureQueue queue;
    private final ProcessPicture processPicture;
    private final AnnouncePictures announcePictures;
    private final BackgroundJobs jobs;
    private final Clock clock;
    private final AtomicBoolean saidNotConfigured = new AtomicBoolean();

    ProcessPictures(
            PictureSource source,
            PictureStore store,
            PictureRenderer renderer,
            PictureQueue queue,
            ProcessPicture processPicture,
            AnnouncePictures announcePictures,
            BackgroundJobs jobs,
            Clock clock) {
        this.source = source;
        this.store = store;
        this.renderer = renderer;
        this.queue = queue;
        this.processPicture = processPicture;
        this.announcePictures = announcePictures;
        this.jobs = jobs;
        this.clock = clock;
    }

    /**
     * Ends normally when pictures fail or cannot be announced. A job that failed would wait for its next attempt, for hours in
     * the end, and the schedule starts no other one meanwhile.
     */
    public void execute() {
        if (!source.configured() || !store.configured() || !renderer.configured()) {
            // The schedule comes back every few minutes, and the settings stay as they are until the next start.
            log.atLevel(saidNotConfigured.getAndSet(true) ? Level.DEBUG : Level.INFO)
                    .log(
                            "No pictures are fetched: oks.media.allowed-hosts, oks.media.storage or oks.media.imgproxy is not"
                                    + " set");
            return;
        }
        Pass pass = new Pass(clock.instant());
        while (!pass.outage() && !isOver(pass)) {
            Optional<ClaimedSource> claimed = queue.claim();
            if (claimed.isEmpty()) {
                break;
            }
            process(claimed.get(), pass);
        }
        report(pass);

        boolean over = isOver(pass);
        // Before the announcement, so that the queue goes on whatever becomes of that. Not after an outage:
        // the schedule brings the next pass, which gives the service some time.
        if (over && !pass.outage() && queue.anyDue()) {
            jobs.enqueue(new ProcessPicturesJob());
        }
        if (over || !queue.othersAreWorking()) {
            announce();
        }
    }

    private boolean isOver(Pass pass) {
        return !clock.instant().isBefore(pass.start.plus(LIMIT));
    }

    /** An {@link Error} is not caught: the lease of the picture runs out, and somebody takes it again. */
    private void process(ClaimedSource claimed, Pass pass) {
        try {
            queue.finish(claimed, processPicture.execute(claimed.url()));
            pass.ready++;
        } catch (RejectedPicture e) {
            queue.reject(claimed, messageOf(e));
            pass.rejected++;
        } catch (UnavailableService e) {
            pass.unavailable = messageOf(e);
            retryLater(claimed, messageOf(e), pass);
        } catch (IOException e) {
            retryLater(claimed, "Failed this time: " + messageOf(e), pass);
        } catch (RuntimeException e) {
            log.warn("Unexpected error with the picture {}", LogText.oneLine(claimed.url()), e);
            retryLater(claimed, "Unexpected error (" + e.getClass().getSimpleName() + ")", pass);
        }
    }

    private void retryLater(ClaimedSource claimed, String reason, Pass pass) {
        queue.retryLater(claimed, reason);
        pass.toRetry++;
    }

    private void announce() {
        try {
            announcePictures.execute();
        } catch (RuntimeException e) {
            log.error("Pictures that are ready could not be announced; the next pass tries again", e);
        }
    }

    private void report(Pass pass) {
        if (pass.ready + pass.rejected + pass.toRetry == 0) {
            return;
        }
        log.info(
                "Pictures: {} ready, {} rejected, {} to be tried again, in {} s{}",
                pass.ready,
                pass.rejected,
                pass.toRetry,
                Duration.between(pass.start, clock.instant()).toSeconds(),
                pass.outage() ? "; stopped by " + pass.unavailable : "");
    }

    private static String messageOf(Exception e) {
        String message = e.getMessage();
        return message == null ? e.getClass().getSimpleName() : message;
    }

    /** What has happened so far. */
    private static final class Pass {

        private final Instant start;
        private int ready;
        private int rejected;
        private int toRetry;
        private @Nullable String unavailable;

        Pass(Instant start) {
            this.start = start;
        }

        boolean outage() {
            return unavailable != null;
        }
    }
}
