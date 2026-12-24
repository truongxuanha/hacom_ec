package vn.oks.media;

import static java.nio.charset.StandardCharsets.UTF_8;

import java.util.Collection;
import java.util.List;
import java.util.Map;

/** The pictures of our own storage, found by the address they were taken from. */
public interface PictureLibrary {

    /** An index on addresses takes entries of about 2,700 bytes at most, and fails the statement for a longer one. */
    int MAX_ADDRESS_BYTES = 2000;

    /** Whether the address is short enough for an index. */
    static boolean canRecord(String sourceUrl) {
        return sourceUrl.getBytes(UTF_8).length <= MAX_ADDRESS_BYTES;
    }

    /**
     * Records addresses not seen before, to be fetched later, and answers with the pictures that are ready, by source address.
     * An address without an answer is to be shown as it is. One that is not {@linkplain #canRecord recorded} never has one.
     * <p>
     * Takes part in the caller's transaction, which must be there. None of these pictures becomes ready before it ends: whoever
     * hears afterwards that one is ready finds what the caller has stored.
     */
    Map<String, Picture> pictures(Collection<String> sourceUrls);

    /** Pictures that were rejected, or failed three times or more. */
    List<Problem> problems();

    /** @param rejected true when it is not tried again; otherwise the next attempt may still succeed */
    record Problem(String sourceUrl, boolean rejected, int attempts, String reason) {}
}
