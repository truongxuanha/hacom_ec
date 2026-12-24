package vn.oks.media.events;

import java.util.Set;

/**
 * These pictures can be shown from our own storage now. Published in a transaction, for 500 of them at most. A listener has to
 * take part in that transaction, and may hear of a picture more than once: when a listener fails, the transaction is rolled
 * back and the pictures are announced one by one, and those it fails for again are announced later.
 *
 * @param sourceUrls the addresses they were taken from
 */
public record PicturesReady(Set<String> sourceUrls) {

    public PicturesReady {
        sourceUrls = Set.copyOf(sourceUrls);
    }
}
