package vn.oks.shared.paging;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import org.jspecify.annotations.Nullable;
import vn.oks.shared.error.DomainException;
import vn.oks.shared.error.PlatformErrorCode;

/**
 * Reads the {@code sort} query parameter, for example {@code -updatedAt,name}: fields in order of priority, a leading
 * {@code -} for descending.
 * <p>
 * Every endpoint passes the fields it can sort by, so a client can never order by an arbitrary column.
 */
public final class SortSpec {

    /** How much of a refused field name the error repeats: enough to recognize it. */
    private static final int MAX_ECHOED_CHARACTERS = 40;

    private SortSpec() {}

    /**
     * Parses the parameter against the fields the endpoint allows.
     *
     * @return the criteria in the order given; empty when there is no parameter, so the endpoint applies its default
     * @throws DomainException {@link PlatformErrorCode#INVALID_SORT} for a field that is not allowed, is empty or is
     *     given twice
     */
    public static List<SortOrder> parse(@Nullable String raw, Set<String> allowed) {
        if (raw == null || raw.isBlank()) {
            return List.of();
        }
        List<SortOrder> orders = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        // Limit -1 keeps trailing empty terms, so "name," is rejected like any other empty field.
        for (String part : raw.split(",", -1)) {
            String term = part.strip();
            boolean descending = term.startsWith("-");
            String property = descending ? term.substring(1) : term;
            if (!allowed.contains(property) || !seen.add(property)) {
                throw new DomainException(
                        PlatformErrorCode.INVALID_SORT,
                        "Cannot sort by '" + abbreviate(property) + "'. Use each of these at most once: "
                                + String.join(", ", new TreeSet<>(allowed)) + ".");
            }
            orders.add(new SortOrder(property, descending ? SortOrder.Direction.DESC : SortOrder.Direction.ASC));
        }
        return List.copyOf(orders);
    }

    /** Counts code points, so a surrogate pair is never cut in half. */
    private static String abbreviate(String text) {
        if (text.codePointCount(0, text.length()) <= MAX_ECHOED_CHARACTERS) {
            return text;
        }
        return text.substring(0, text.offsetByCodePoints(0, MAX_ECHOED_CHARACTERS)) + "...";
    }
}
