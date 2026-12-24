package vn.oks.catalog.adapter.in.event;

import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;
import vn.oks.catalog.application.command.RebuildPagesOfPictures;
import vn.oks.media.events.PicturesReady;

/** Called by the publisher within its transaction: when the pages cannot be built, the pictures are announced again. */
@Component
class PicturesReadyListener {

    private final RebuildPagesOfPictures rebuildPages;

    PicturesReadyListener(RebuildPagesOfPictures rebuildPages) {
        this.rebuildPages = rebuildPages;
    }

    @EventListener
    void on(PicturesReady event) {
        rebuildPages.execute(event.sourceUrls());
    }
}
