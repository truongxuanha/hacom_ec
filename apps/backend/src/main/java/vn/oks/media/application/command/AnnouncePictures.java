package vn.oks.media.application.command;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Consumer;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.CannotCreateTransactionException;
import vn.oks.media.application.port.out.PictureQueue;
import vn.oks.shared.runtime.WorkerRole;

/**
 * Tells the other modules which pictures are ready: many with one event, and one by one when a listener fails, so that a
 * picture it fails for does not hold back the others. That one is tried again in the next pass.
 * <p>
 * When a listener fails for one picture after the other, it is not about the pictures. The rest is left to the next pass then:
 * passes that try thousands of them would wait for each other, until every thread for jobs is taken.
 */
@Service
@WorkerRole
class AnnouncePictures {

    /** For one event: the listeners do their work within its transaction. */
    private static final int LIMIT = 500;

    /** So many failures one by one, and no success before them, end the pass. */
    private static final int FAILURES_TO_GIVE_UP = 20;

    private static final Logger log = LoggerFactory.getLogger(AnnouncePictures.class);

    private final PictureQueue queue;
    private final AnnounceTogether announceTogether;
    private final Consumer<List<UUID>> order;

    @Autowired
    AnnouncePictures(PictureQueue queue, AnnounceTogether announceTogether) {
        this(queue, announceTogether, Collections::shuffle);
    }

    /** @param order puts the pictures of a batch that failed into the order they are tried in */
    AnnouncePictures(PictureQueue queue, AnnounceTogether announceTogether, Consumer<List<UUID>> order) {
        this.queue = queue;
        this.announceTogether = announceTogether;
        this.order = order;
    }

    /**
     * What there is to announce now. What becomes ready meanwhile is announced by whoever has finished it; here it would come
     * one by one, and build the pages of a product once for each of its pictures. What a listener throws is logged and not
     * passed on.
     *
     * @throws RuntimeException when the database does not answer
     */
    void execute() {
        Failures failures = new Failures();
        boolean more = true;
        while (more) {
            // Not those that have failed: they would come again and again.
            Map<UUID, String> pictures = queue.unannounced(LIMIT, failures.pictures.keySet());
            boolean goOn = pictures.isEmpty() || failureOf(pictures) == null || announceEach(pictures, failures);
            more = goOn && pictures.size() == LIMIT;
        }
        failures.report();
    }

    /** @return false when it was given up */
    private boolean announceEach(Map<UUID, String> pictures, Failures failures) {
        // Another order each time: otherwise a few that always fail could keep those behind them from ever being tried.
        List<UUID> ids = new ArrayList<>(pictures.keySet());
        order.accept(ids);
        int failed = 0;
        for (int tried = 0; tried < ids.size(); tried++) {
            if (failed == FAILURES_TO_GIVE_UP && failed == tried) {
                failures.givenUp = true;
                return false;
            }
            UUID id = ids.get(tried);
            String address = Objects.requireNonNull(pictures.get(id));
            RuntimeException failure = failureOf(Map.of(id, address));
            if (failure != null) {
                failures.add(id, address, failure);
                failed++;
            }
        }
        return true;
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

    /** Of one pass. */
    private static final class Failures {

        private final Map<UUID, String> pictures = new LinkedHashMap<>();
        private @Nullable RuntimeException first;
        private boolean givenUp;

        void add(UUID id, String address, RuntimeException failure) {
            pictures.put(id, address);
            if (first == null) {
                first = failure;
            }
        }

        void report() {
            if (first != null) {
                log.error(
                        "{} pictures could not be announced and are tried again in the next pass{}. The first one is {}",
                        pictures.size(),
                        givenUp ? ", with the others: given up, because it failed for one after the other" : "",
                        LogText.oneLine(pictures.values().iterator().next()),
                        first);
            }
        }
    }
}
