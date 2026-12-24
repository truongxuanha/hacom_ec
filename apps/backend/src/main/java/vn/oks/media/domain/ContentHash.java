package vn.oks.media.domain;

import java.util.regex.Pattern;
import org.jmolecules.ddd.annotation.ValueObject;

/** The SHA-256 of an original file, in lowercase hex. It identifies a picture and is part of its public addresses. */
@ValueObject
public record ContentHash(String value) {

    private static final Pattern FORM = Pattern.compile("[0-9a-f]{64}");

    public ContentHash {
        if (!FORM.matcher(value).matches()) {
            throw new IllegalArgumentException("A content hash has 64 characters 0-9 and a-f");
        }
    }

    @Override
    public String toString() {
        return value;
    }
}
