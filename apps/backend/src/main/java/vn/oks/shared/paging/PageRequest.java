package vn.oks.shared.paging;

import vn.oks.shared.error.DomainException;
import vn.oks.shared.error.PlatformErrorCode;

/**
 * One page of a public list, by number. A value out of range is refused with
 * {@link PlatformErrorCode#INVALID_PAGING}.
 *
 * @param page page number, starting at 1
 * @param size items per page, 1 to {@link #MAX_SIZE}
 */
public record PageRequest(int page, int size) {

    public static final int MAX_SIZE = 100;

    public PageRequest {
        if (page < 1) {
            throw new DomainException(PlatformErrorCode.INVALID_PAGING, "page must be 1 or greater.");
        }
        requireValidSize(size);
    }

    static void requireValidSize(int size) {
        if (size < 1 || size > MAX_SIZE) {
            throw new DomainException(PlatformErrorCode.INVALID_PAGING, "size must be between 1 and " + MAX_SIZE + ".");
        }
    }
}
