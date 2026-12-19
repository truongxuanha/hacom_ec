package vn.oks.shared.paging;

/** One sort criterion; see {@link SortSpec}. */
public record SortOrder(String property, Direction direction) {

    public enum Direction {
        ASC,
        DESC
    }
}
