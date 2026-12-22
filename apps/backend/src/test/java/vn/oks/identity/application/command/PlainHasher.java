package vn.oks.identity.application.command;

import java.util.ArrayList;
import java.util.List;
import vn.oks.identity.application.port.out.PasswordHasher;
import vn.oks.identity.domain.PasswordPolicy;

/** A hash that can be read: {@code hash:} and the password in its composed form. Says where its work was done. */
final class PlainHasher implements PasswordHasher {

    private final TransactionProbe transaction;

    /** One entry per call: {@code "hash@out"}, {@code "matches@in"}. */
    final List<String> calls = new ArrayList<>();

    PlainHasher(TransactionProbe transaction) {
        this.transaction = transaction;
    }

    @Override
    public String hash(String raw) {
        note("hash");
        return "hash:" + PasswordPolicy.normalize(raw);
    }

    @Override
    public boolean matches(String raw, String hash) {
        note("matches");
        return hash.equals("hash:" + PasswordPolicy.normalize(raw));
    }

    @Override
    public void burnTimeForUnknownUser(String raw) {
        throw new AssertionError("not used here");
    }

    private void note(String call) {
        calls.add(call + (transaction.open ? "@in" : "@out"));
    }
}
