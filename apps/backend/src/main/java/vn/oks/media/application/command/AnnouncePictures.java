package vn.oks.media.application.command;

import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.oks.media.application.port.out.PictureQueue;
import vn.oks.media.events.PicturesReady;
import vn.oks.shared.runtime.WorkerRole;

/** Tells the other modules which pictures are ready. */
@Service
@WorkerRole
class AnnouncePictures {

    /** For one event: the listeners do their work within its transaction. */
    private static final int LIMIT = 500;

    private final PictureQueue queue;
    private final ApplicationEventPublisher events;

    AnnouncePictures(PictureQueue queue, ApplicationEventPublisher events) {
        this.queue = queue;
        this.events = events;
    }

    /**
     * One event with some of them, in a transaction of its own. When a listener fails, they are still to be announced.
     *
     * @return whether there may be more
     */
    @Transactional
    public boolean announceSome() {
        Map<UUID, String> pictures = queue.unannounced(LIMIT);
        if (!pictures.isEmpty()) {
            events.publishEvent(new PicturesReady(Set.copyOf(pictures.values())));
            queue.announced(pictures.keySet());
        }
        return pictures.size() == LIMIT;
    }
}
