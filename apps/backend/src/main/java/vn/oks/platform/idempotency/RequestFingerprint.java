package vn.oks.platform.idempotency;

import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

/** The hash that tells whether two requests with the same key ask for the same thing. */
final class RequestFingerprint {

    private RequestFingerprint() {}

    /**
     * Hashes a request with SHA-256.
     *
     * @param canonicalJson the content of the request, written so that equal content gives equal bytes
     * @return 64 lowercase hex characters
     */
    static String sha256Hex(byte[] canonicalJson) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(canonicalJson));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("Every Java platform provides SHA-256", e);
        }
    }
}
