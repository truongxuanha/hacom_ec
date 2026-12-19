package vn.oks.shared.paging;

import org.jspecify.annotations.Nullable;
import vn.oks.shared.error.PlatformErrorCode;

/**
 * The next slice of a keyset-paged list. A size out of range is refused with
 * {@link PlatformErrorCode#INVALID_PAGING}.
 *
 * @param cursor {@code nextCursor} of the previous response (see {@link Cursor}), or {@code null} for the first slice
 * @param size items per slice, 1 to {@link PageRequest#MAX_SIZE}
 */
public record CursorRequest(@Nullable String cursor, int size) {

    public CursorRequest {
        PageRequest.requireValidSize(size);
    }
}
