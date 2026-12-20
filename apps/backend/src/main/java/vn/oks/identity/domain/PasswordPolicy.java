package vn.oks.identity.domain;

import vn.oks.shared.error.DomainException;

/**
 * What a new password must be: long enough, and not the address it signs in with. No rules about kinds of characters (NIST
 * SP 800-63B).
 */
public final class PasswordPolicy {

    private static final int MIN_LENGTH = 12;

    /** Far above any passphrase, and a bound on what a request can make the server hash. */
    private static final int MAX_LENGTH = 256;

    private PasswordPolicy() {}

    /**
     * Refuses a password that breaks these rules.
     *
     * @throws DomainException {@link IdentityErrorCode#WEAK_PASSWORD}
     */
    public static void check(String password, Email email) {
        // Characters as a person counts them, not the two halves Java makes of an emoji.
        int length = password.codePointCount(0, password.length());
        if (length < MIN_LENGTH || length > MAX_LENGTH) {
            throw weak("Use between " + MIN_LENGTH + " and " + MAX_LENGTH + " characters.");
        }
        if (password.equalsIgnoreCase(email.value()) || password.equalsIgnoreCase(email.localPart())) {
            throw weak("The password must not be the email address or the part before the @.");
        }
    }

    private static DomainException weak(String detail) {
        return new DomainException(IdentityErrorCode.WEAK_PASSWORD, detail);
    }
}
