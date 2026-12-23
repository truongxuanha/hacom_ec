package vn.oks.identity.domain;

import java.util.regex.Pattern;
import org.jmolecules.ddd.annotation.ValueObject;

/** Something a role allows, written {@code <module>:<action>}, for example {@code identity:manage}. */
@ValueObject
public record Permission(String code) {

    private static final Pattern FORM = Pattern.compile("[a-z][a-z-]*:[a-z][a-z-]*");

    public Permission {
        if (!FORM.matcher(code).matches()) {
            throw new IllegalArgumentException("A permission is written <module>:<action>, not '" + code + "'");
        }
    }
}
