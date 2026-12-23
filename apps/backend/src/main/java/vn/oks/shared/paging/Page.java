package vn.oks.shared.paging;

import com.fasterxml.jackson.annotation.JsonProperty;
import java.util.List;

/**
 * Response of a list paged by number.
 *
 * @param totalItems number of items in the whole list, not only on this page
 */
public record Page<T>(List<T> items, int page, int size, long totalItems) {

    public Page {
        items = List.copyOf(items);
    }

    /** Zero for an empty list. */
    // Not a record component, so Jackson only includes it in the response when told to.
    @JsonProperty
    public int totalPages() {
        return Math.toIntExact(Math.ceilDiv(totalItems, size));
    }
}
