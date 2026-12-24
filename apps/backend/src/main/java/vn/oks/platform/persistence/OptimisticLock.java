package vn.oks.platform.persistence;

import vn.oks.shared.error.DomainException;
import vn.oks.shared.error.PlatformErrorCode;

/**
 * Refuses a change to something that has changed since it was read, with {@link PlatformErrorCode#PRECONDITION_FAILED}.
 * <p>
 * The version in the condition of the {@code UPDATE} is the lock: of two changes made to the same reading, the second finds
 * no row. That covers the time since this transaction read the row. What changed before that, while a client was looking at
 * it, shows only when the version the client sends is compared with the one just read: such a use case needs both checks.
 */
public final class OptimisticLock {

    private OptimisticLock() {}

    /**
     * @param rows how many the {@code UPDATE ... WHERE id = ? AND version = ?} has changed
     * @param what for the message, such as "product"
     */
    public static void requireUpdated(int rows, String what) {
        if (rows == 0) {
            throw changed(what);
        }
    }

    /**
     * @param expected the version the client has seen
     * @param what for the message, such as "product"
     */
    public static void requireSameVersion(long stored, long expected, String what) {
        if (stored != expected) {
            throw changed(what);
        }
    }

    private static DomainException changed(String what) {
        return new DomainException(
                PlatformErrorCode.PRECONDITION_FAILED, "The " + what + " was changed in the meantime; read it again");
    }
}
