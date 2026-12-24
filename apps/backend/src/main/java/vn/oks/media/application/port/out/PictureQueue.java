package vn.oks.media.application.port.out;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import vn.oks.media.application.ClaimedSource;
import vn.oks.media.application.SourceProblem;
import vn.oks.media.domain.Asset;
import vn.oks.media.domain.ContentHash;

/**
 * The addresses of pictures and what became of them. A worker claims one, fetches it outside any transaction, and then
 * calls {@link #finish}, {@link #reject} or {@link #retryLater}.
 * <p>
 * A claim is a lease. Once it has run out, another worker may claim the picture as well, and the first one can come back late.
 * Its failure is then ignored, without an error: {@link #reject} and {@link #retryLater} change nothing once somebody else has
 * claimed the picture, or it is no longer waiting to be fetched. So nobody ends the lease of another by failing. Its success
 * counts: the content is right, whoever has fetched it.
 */
public interface PictureQueue {

    /**
     * Adds the addresses that are not there yet. Needs the transaction of the caller. One of more than 2,000 bytes in UTF-8 is
     * left out: it cannot be stored, and must not fail what the caller does.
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
     * all workers together. One that nobody came back from is due again when its lease has run out. Never waits for a
     * transaction that called {@link #ready}; it takes another picture instead.
     */
    Optional<ClaimedSource> claim();

    Optional<Asset> asset(ContentHash hash);

    /**
     * Makes the picture ready and notes that the pages have to be told. Changes nothing when it is ready already. One that was
     * rejected since the claim becomes ready as well: having the picture proves the rejection wrong.
     */
    void finish(ClaimedSource claimed, Asset asset);

    /** For a picture that will never work. It is not tried again until {@link #resetRejected}. */
    void reject(ClaimedSource claimed, String reason);

    /** For a failure that may pass: after 1 minute, then 2, 4 and so on, up to 6 hours. It never gives up. */
    void retryLater(ClaimedSource claimed, String reason);

    /** Whether any picture is claimed. Ask when your own is done; then it is somebody else's. */
    boolean othersAreWorking();

    /** Whether a picture is waiting to be claimed, even if {@link #claim} has to refuse it because two are being worked on. */
    boolean anyDue();

    /**
     * Pictures that are ready and still to be announced, address by id, oldest first.
     *
     * @param except pictures to leave out
     */
    Map<UUID, String> unannounced(int limit, Collection<UUID> except);

    /**
     * Notes that these are announced, unless the transaction of the caller, which must be there, is rolled back. Until it
     * ends, everybody else who announces waits. Locks no picture: the listeners lock products, and building a page takes these
     * two locks in the other order.
     *
     * @return those that were still to be announced; somebody else has announced the others
     */
    Set<UUID> announced(Collection<UUID> sourceIds);

    /**
     * Makes every rejected picture due again, as if it was new. Not to be called in a transaction: it changes one at a time.
     *
     * @return how many
     */
    int resetRejected();

    /** Rejected, or failed three times or more, in the order of their addresses. */
    List<SourceProblem> problems();
}
