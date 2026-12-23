package vn.oks.identity.application.port.out;

/** One-way hashing of passwords. */
public interface PasswordHasher {

    /** A salted hash that names its algorithm and parameters. */
    String hash(String raw);

    boolean matches(String raw, String hash);

    /** Spends what a check costs, so that an unknown address is not answered faster than a wrong password. */
    void burnTimeForUnknownUser(String raw);
}
