package vn.oks.media.application.port.out;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import vn.oks.media.application.ClaimedSource;
import vn.oks.media.application.SourceProblem;
import vn.oks.media.domain.Asset;
import vn.oks.media.domain.ContentHash;

/**
 * The addresses of pictures and what became of them. A worker claims one, fetches it outside any transaction, and then
 * calls {@link #finish}, {@link #reject} or {@link #retryLater}.
 * <p>
 * A claim is a lease. Once it has run out, another worker may have the picture as well, so the first one can come back late:
 * what it says about a picture that is ready by then is ignored.
 */
public interface PictureQueue {

    /**
     * Adds the addresses that are not there yet. Needs the transaction of the caller.
     *
     * @return the new ones
     */
    List<String> register(Collection<String> sourceUrls);

    /**
     * The pictures that are ready, by address. Needs the transaction of the caller, and until it ends none of the given
     * addresses changes, whatever its state: a page that was built without a picture is stored before the picture becomes
     * ready, and so before anybody is told to build the page again.
     */
    Map<String, Asset> ready(Collection<String> sourceUrls);

    /**
     * The next picture that is due, for five minutes. Empty when there is none, or when two are being worked on already, by
     * all workers together. Never waits for a transaction that called {@link #ready}; it takes another picture instead.
     */
    Optional<ClaimedSource> claim();

    Optional<Asset> asset(ContentHash hash);

    /** Makes the picture ready and notes that the pages have to be told. Changes nothing when it is ready already. */
    void finish(UUID sourceId, Asset asset);

    /** For a picture that will never work. It is not tried again until {@link #resetRejected}. */
    void reject(UUID sourceId, String reason);

    /** For a failure that may pass: after 1 minute, then 2, 4 and so on, up to 6 hours. It never gives up. */
    void retryLater(UUID sourceId, String reason);

    /** Whether any picture is claimed. Ask when your own is done; then it is somebody else's. */
    boolean othersAreWorking();

    /**
     * Makes every rejected picture due again, as if it was new.
     *
     * @return how many
     */
    int resetRejected();

    /** Rejected, or failed three times or more, in the order of their addresses. */
    List<SourceProblem> problems();
}
