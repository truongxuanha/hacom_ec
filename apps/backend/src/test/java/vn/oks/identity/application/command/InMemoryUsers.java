package vn.oks.identity.application.command;

import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import vn.oks.identity.application.port.out.UserRepository;
import vn.oks.identity.domain.Email;
import vn.oks.identity.domain.User;
import vn.oks.identity.domain.UserId;

/**
 * Users kept in memory. Like a database, it hands out copies: a use case that changes a user and forgets to store it
 * leaves the stored one as it was.
 */
final class InMemoryUsers implements UserRepository {

    private final TransactionProbe transaction;
    private final Map<UserId, User> stored = new HashMap<>();

    /** What was called, and whether a transaction was open at the time: {@code "lockBootstrap@in"}, {@code "insert@out"}. */
    final List<String> calls = new ArrayList<>();

    InMemoryUsers(TransactionProbe transaction) {
        this.transaction = transaction;
    }

    User add(User user) {
        stored.put(user.id(), copyOf(user));
        return user;
    }

    /** What is stored now. */
    User stored(UserId id) {
        return copyOf(Objects.requireNonNull(stored.get(id), "no such user is stored"));
    }

    int count() {
        return stored.size();
    }

    @Override
    public Optional<User> findById(UserId id) {
        note("findById");
        return Optional.ofNullable(stored.get(id)).map(InMemoryUsers::copyOf);
    }

    @Override
    public Optional<User> findByEmail(Email email) {
        note("findByEmail");
        return stored.values().stream()
                .filter(user -> user.email().equals(email))
                .findFirst()
                .map(InMemoryUsers::copyOf);
    }

    @Override
    public boolean anyUserExists() {
        note("anyUserExists");
        return !stored.isEmpty();
    }

    @Override
    public void lockBootstrap() {
        note("lockBootstrap");
    }

    @Override
    public void insert(User user) {
        note("insert");
        stored.put(user.id(), copyOf(user));
    }

    @Override
    public void update(User user) {
        note("update");
        User current = stored.get(user.id());
        if (current == null || current.version() != user.version()) {
            throw new IllegalStateException("The stored user is not the one that was read");
        }
        stored.put(
                user.id(),
                User.restore(
                        user.id(),
                        user.email(),
                        user.displayName(),
                        user.passwordHash(),
                        user.passwordChangeRequired(),
                        user.enabled(),
                        user.roles(),
                        user.lastLoginAt(),
                        user.version() + 1));
    }

    @Override
    public void recordLogin(UserId id, Instant at) {
        throw new AssertionError("not used here");
    }

    private void note(String call) {
        calls.add(call + (transaction.open ? "@in" : "@out"));
    }

    private static User copyOf(User user) {
        return User.restore(
                user.id(),
                user.email(),
                user.displayName(),
                user.passwordHash(),
                user.passwordChangeRequired(),
                user.enabled(),
                user.roles(),
                user.lastLoginAt(),
                user.version());
    }
}
