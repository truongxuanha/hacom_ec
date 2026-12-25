package vn.oks.media.application.command;

import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.oks.media.application.port.out.PictureQueue;
import vn.oks.media.events.PicturesReady;
import vn.oks.shared.runtime.WorkerRole;

/** Announces some pictures with one event. A class of its own because of the transaction, which starts at its border. */
@Service
@WorkerRole
class AnnounceTogether {

    private final PictureQueue queue;
    private final ApplicationEventPublisher events;

    AnnounceTogether(PictureQueue queue, ApplicationEventPublisher events) {
        this.queue = queue;
        this.events = events;
    }

    /**
     * Leaves out those that somebody else has announced meanwhile. When a listener fails, all of them stay to be announced.
     * <p>
     * The listener that rebuilds pages takes the lock of the catalogue on brands and categories, and this has written to a
     * table before. That is safe only as long as nobody who has that lock waits for {@code media.unannounced}: a migration
     * that changes that table must not take it.
     *
     * @param pictures address by id
     */
    @Transactional
    public void execute(Map<UUID, String> pictures) {
        Set<String> addresses =
                queue.announced(pictures.keySet()).stream().map(pictures::get).collect(Collectors.toUnmodifiableSet());
        if (!addresses.isEmpty()) {
            events.publishEvent(new PicturesReady(addresses));
        }
    }
}
