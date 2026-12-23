package vn.oks.shared.paging;

import java.util.List;
import org.jspecify.annotations.Nullable;

/**
 * Response of a keyset-paged list.
 *
 * @param nextCursor what to send to get the following slice, or {@code null} when there is none
 */
public record CursorPage<T>(List<T> items, @Nullable String nextCursor, boolean hasMore) {

    public CursorPage {
        items = List.copyOf(items);
    }
}
