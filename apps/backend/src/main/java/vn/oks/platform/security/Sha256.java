package vn.oks.platform.security;

import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

/**
 * A fingerprint of data, to compare it or to use it as a key without keeping the data itself. Not for passwords.
 * <p>
 * Fingerprints are stored in PostgreSQL and Valkey and compared with those of other versions, so their form never changes.
 */
public final class Sha256 {

    private Sha256() {}

    /** @return 64 lowercase hex characters */
    public static String hex(byte[] data) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(data));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("Every Java platform has SHA-256", e);
        }
    }
}
