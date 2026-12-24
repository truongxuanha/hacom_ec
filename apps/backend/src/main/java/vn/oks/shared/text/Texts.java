package vn.oks.shared.text;

import java.nio.charset.StandardCharsets;
import org.jspecify.annotations.Nullable;
import vn.oks.shared.error.DomainException;
import vn.oks.shared.error.ErrorCode;

/** The form texts are stored in: without surrounding spaces, and null instead of nothing. */
public final class Texts {

    private Texts() {}

    /** One line that has to be there. */
    public static String required(String raw, String field, int maxLength, ErrorCode code) {
        String text = line(raw, field, maxLength, code);
        if (text == null) {
            throw new DomainException(code, field + " must not be empty.");
        }
        return text;
    }

    /** One line, or null when there is nothing in it. */
    public static @Nullable String line(@Nullable String raw, String field, int maxLength, ErrorCode code) {
        String text = text(raw, field, maxLength, code);
        if (text != null && text.chars().anyMatch(Character::isISOControl)) {
            throw new DomainException(code, field + " must be a single line without control characters.");
        }
        return text;
    }

    /** Text of any number of lines, or null when there is nothing in it. */
    public static @Nullable String text(@Nullable String raw, String field, int maxLength, ErrorCode code) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        String text = raw.strip();
        if (text.length() > maxLength) {
            throw new DomainException(code, field + " must not be longer than " + maxLength + " characters.");
        }
        if (!isStorable(text)) {
            throw new DomainException(code, field + " must not contain a NUL character or half of a surrogate pair.");
        }
        return text;
    }

    /** PostgreSQL refuses a NUL character. Half of a surrogate pair would arrive there as a question mark. */
    public static boolean isStorable(String text) {
        return text.indexOf('\0') < 0 && StandardCharsets.UTF_8.newEncoder().canEncode(text);
    }
}
