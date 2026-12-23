package vn.oks.identity.domain;

import java.util.Locale;
import org.jmolecules.ddd.annotation.ValueObject;
import vn.oks.shared.error.DomainException;

/**
 * The address a user signs in with, in the one form it is stored, compared and counted in: without the surrounding spaces
 * and in lower case. Every instance holds that form.
 */
@ValueObject
public record Email(String value) {

    private static final int MAX_LENGTH = 254;

    public Email {
        value = stripSpaces(value).toLowerCase(Locale.ROOT);
        if (!isAddress(value)) {
            throw new DomainException(IdentityErrorCode.INVALID_EMAIL, "The email address is not valid.");
        }
    }

    public static Email of(String raw) {
        return new Email(raw);
    }

    /** What comes before the {@code @}. */
    public String localPart() {
        return value.substring(0, value.indexOf('@'));
    }

    /** One {@code @}, something before it, and after it at least two labels, none of them empty. */
    private static boolean isAddress(String address) {
        int at = address.indexOf('@');
        if (at <= 0 || at != address.lastIndexOf('@') || address.length() > MAX_LENGTH) {
            return false;
        }
        String domain = address.substring(at + 1);
        return domain.indexOf('.') > 0
                && !domain.endsWith(".")
                && !domain.contains("..")
                && address.codePoints().noneMatch(Email::cannotBeSeen);
    }

    /** Also the no-break spaces that {@link String#strip()} keeps and that come along with a pasted address. */
    private static String stripSpaces(String raw) {
        int start = 0;
        int end = raw.length();
        while (start < end && isSpace(raw.charAt(start))) {
            start++;
        }
        while (end > start && isSpace(raw.charAt(end - 1))) {
            end--;
        }
        return raw.substring(start, end);
    }

    private static boolean isSpace(int codePoint) {
        return Character.isWhitespace(codePoint) || Character.isSpaceChar(codePoint);
    }

    /**
     * Spaces, control and formatting characters, and halves of a surrogate pair: an address with one of them looks like
     * another, cannot be typed again, or cannot be stored.
     */
    private static boolean cannotBeSeen(int codePoint) {
        int type = Character.getType(codePoint);
        return isSpace(codePoint)
                || Character.isISOControl(codePoint)
                || type == Character.FORMAT
                || type == Character.SURROGATE;
    }
}
