package vn.oks.identity.domain;

import java.text.Normalizer;
import vn.oks.shared.error.DomainException;

/**
 * What a new password must be: long enough, and not the address it signs in with. No rules about kinds of characters (NIST
 * SP 800-63B).
 */
public final class PasswordPolicy {

    /** Owner decision of 2026-12-22: 8 characters (NIST SP 800-63B-4 asks 15 when the password is the only factor). */
    private static final int MIN_LENGTH = 8;

    /** Far above any passphrase, and a bound on what a request can make the server hash. */
    private static final int MAX_LENGTH = 256;

    /**
     * No password of an allowed length takes this many Java chars, composed or not. Nothing longer is composed, hashed or
     * compared: it cannot be anyone's password, and it is what a request can make the server work on.
     */
    public static final int MAX_INPUT_CHARS = 4096;

    private PasswordPolicy() {}

    /**
     * The one form a password is counted and hashed in (Unicode NFC, as NIST SP 800-63B says). Keyboards and input methods
     * send the same letters composed or as a letter and its marks, Vietnamese ones included, and both must be one password.
     */
    public static String normalize(String password) {
        // Composing a long run of marks takes quadratic time, and this runs on whatever a sign-in request sends.
        return password.length() > MAX_INPUT_CHARS ? password : Normalizer.normalize(password, Normalizer.Form.NFC);
    }

    /**
     * Refuses a password that breaks these rules.
     *
     * @throws DomainException {@link IdentityErrorCode#WEAK_PASSWORD}
     */
    public static void check(String password, Email email) {
        String composed = normalize(password);
        // Characters as a person counts them, not the two halves Java makes of an emoji.
        int length = composed.codePointCount(0, composed.length());
        if (length < MIN_LENGTH || length > MAX_LENGTH) {
            throw weak("Use between " + MIN_LENGTH + " and " + MAX_LENGTH + " characters.");
        }
        if (composed.equalsIgnoreCase(normalize(email.value()))
                || composed.equalsIgnoreCase(normalize(email.localPart()))) {
            throw weak("The password must not be the email address or the part before the @.");
        }
    }

    private static DomainException weak(String detail) {
        return new DomainException(IdentityErrorCode.WEAK_PASSWORD, detail);
    }
}
