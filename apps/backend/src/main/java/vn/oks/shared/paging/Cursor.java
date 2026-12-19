package vn.oks.shared.paging;

import static java.nio.charset.StandardCharsets.UTF_8;

import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.util.Base64;
import java.util.List;
import vn.oks.shared.error.DomainException;
import vn.oks.shared.error.PlatformErrorCode;

/**
 * The opaque cursor of keyset paging: the sort values and the id of the last item of a slice, as unpadded base64url.
 * <p>
 * A cursor comes back from the client, so it is untrusted: {@link #decode} only proves that it is well formed. The
 * caller must still check the number and format of the values and reject a mismatch with
 * {@link PlatformErrorCode#INVALID_CURSOR}.
 */
public final class Cursor {

    /** ASCII unit separator: a control character that sort values do not contain. */
    private static final String SEPARATOR = "\u001F";

    private Cursor() {}

    /**
     * Packs the values, in order, into a cursor.
     *
     * @throws IllegalArgumentException when there is nothing to encode or a value contains the separator, because the
     *     cursor would not decode back to the same values
     */
    public static String encode(List<String> values) {
        if (values.stream().anyMatch(value -> value.contains(SEPARATOR))) {
            throw new IllegalArgumentException("A cursor value must not contain the unit separator U+001F");
        }
        String joined = String.join(SEPARATOR, values);
        if (joined.isEmpty()) {
            throw new IllegalArgumentException("A cursor needs at least one non-empty value");
        }
        return Base64.getUrlEncoder().withoutPadding().encodeToString(joined.getBytes(UTF_8));
    }

    /**
     * Unpacks the values of a cursor.
     *
     * @throws DomainException {@link PlatformErrorCode#INVALID_CURSOR} when the text is not a cursor
     */
    public static List<String> decode(String cursor) {
        if (cursor.isEmpty()) {
            throw invalid();
        }
        try {
            byte[] bytes = Base64.getUrlDecoder().decode(cursor);
            // A new decoder reports malformed input; new String(bytes, UTF_8) would silently replace it.
            String joined = UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString();
            return List.of(joined.split(SEPARATOR, -1));
        } catch (IllegalArgumentException | CharacterCodingException e) {
            throw invalid();
        }
    }

    private static DomainException invalid() {
        return new DomainException(PlatformErrorCode.INVALID_CURSOR, "The cursor is not valid.");
    }
}
