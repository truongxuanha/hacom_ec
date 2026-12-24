package vn.oks.media.application.command;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.CannotCreateTransactionException;
import vn.oks.media.application.port.out.PictureQueue;
import vn.oks.shared.runtime.WorkerRole;

/**
 * Tells the other modules which pictures are ready: many with one event, and one by one when a listener fails, so that a
 * picture it fails for does not hold back the others. That one is tried again in the next pass.
 */
@Service
@WorkerRole
class AnnouncePictures {

    /** For one event: the listeners do their work within its transaction. */
    private static final int LIMIT = 500;

    private static final Logger log = LoggerFactory.getLogger(AnnouncePictures.class);

    private final PictureQueue queue;
    private final AnnounceTogether announceTogether;

    AnnouncePictures(PictureQueue queue, AnnounceTogether announceTogether) {
        this.queue = queue;
        this.announceTogether = announceTogether;
    }

    /**
     * Everything there is to announce. What a listener throws is logged and not passed on.
     *
     * @throws RuntimeException when the database does not answer
     */
    void execute() {
        Map<UUID, String> failed = new LinkedHashMap<>();
        RuntimeException first = null;
        while (true) {
            // Not those that have failed, or this would never end.
            Map<UUID, String> pictures = queue.unannounced(LIMIT, failed.keySet());
            if (pictures.isEmpty()) {
                break;
            }
            if (failureOf(pictures) == null) {
                continue;
            }
            for (Map.Entry<UUID, String> picture : pictures.entrySet()) {
                RuntimeException failure = failureOf(Map.of(picture.getKey(), picture.getValue()));
                if (failure != null) {
                    failed.put(picture.getKey(), picture.getValue());
                    first = first == null ? failure : first;
                }
            }
        }
        if (first != null) {
            log.error(
                    "{} pictures could not be announced and are tried again in the next pass. The first one is {}",
                    failed.size(),
                    LogText.oneLine(failed.values().iterator().next()),
                    first);
        }
    }

    private @Nullable RuntimeException failureOf(Map<UUID, String> pictures) {
        try {
            announceTogether.execute(pictures);
            return null;
        } catch (CannotCreateTransactionException e) {
            // The database is down, which is not about these pictures: each of the others would wait for it as well.
            throw e;
        } catch (RuntimeException e) {
            return e;
        }
    }
}
