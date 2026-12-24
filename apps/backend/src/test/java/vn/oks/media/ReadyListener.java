package vn.oks.media;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import org.springframework.context.event.EventListener;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import vn.oks.media.events.PicturesReady;

/** Hears which pictures are ready, as catalog does. Reset it before each test. */
public class ReadyListener {

    private final List<Set<String>> heard = new CopyOnWriteArrayList<>();
    private volatile Runnable first = () -> {};

    public void reset() {
        heard.clear();
        first = () -> {};
    }

    /** Before an event counts as heard. What it throws goes to the publisher. */
    public void first(Runnable action) {
        first = action;
    }

    /** The addresses of each event. */
    public List<Set<String>> heard() {
        return List.copyOf(heard);
    }

    @EventListener
    void on(PicturesReady event) {
        assertThat(TransactionSynchronizationManager.isActualTransactionActive())
                .isTrue();
        first.run();
        heard.add(event.sourceUrls());
    }
}
