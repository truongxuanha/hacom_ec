package vn.oks.identity.domain;

import java.time.Instant;
import java.util.Collections;
import java.util.EnumSet;
import java.util.Set;
import org.jmolecules.ddd.annotation.AggregateRoot;
import org.jmolecules.ddd.annotation.Identity;
import org.jspecify.annotations.Nullable;

/** A person who may sign in to the admin side. */
@AggregateRoot
public final class User {

    @Identity
    private final UserId id;

    private final Email email;
    private final String displayName;
    private final boolean enabled;
    private final EnumSet<RoleCode> roles = EnumSet.noneOf(RoleCode.class);

    /** As read: the repository refuses to store changes when the stored one has moved on. */
    private final long version;

    private String passwordHash;
    private boolean passwordChangeRequired;
    private @Nullable Instant lastLoginAt;

    private User(
            UserId id,
            Email email,
            String displayName,
            String passwordHash,
            boolean passwordChangeRequired,
            boolean enabled,
            Set<RoleCode> roles,
            @Nullable Instant lastLoginAt,
            long version) {
        this.id = id;
        this.email = email;
        this.displayName = displayName;
        this.passwordHash = passwordHash;
        this.passwordChangeRequired = passwordChangeRequired;
        this.enabled = enabled;
        this.roles.addAll(roles);
        this.lastLoginAt = lastLoginAt;
        this.version = version;
    }

    /** The first administrator, whose password came from the environment and so has to be changed. */
    public static User createBootstrapAdmin(UserId id, Email email, String displayName, String passwordHash) {
        return new User(id, email, displayName, passwordHash, true, true, EnumSet.of(RoleCode.ADMINISTRATOR), null, 0);
    }

    /** A user as it was stored; for the repository. */
    public static User restore(
            UserId id,
            Email email,
            String displayName,
            String passwordHash,
            boolean passwordChangeRequired,
            boolean enabled,
            Set<RoleCode> roles,
            @Nullable Instant lastLoginAt,
            long version) {
        return new User(
                id, email, displayName, passwordHash, passwordChangeRequired, enabled, roles, lastLoginAt, version);
    }

    /** The password is the user's own from here on. */
    public void changePassword(String newHash) {
        passwordHash = newHash;
        passwordChangeRequired = false;
    }

    public void recordLogin(Instant at) {
        lastLoginAt = at;
    }

    public void assignRoles(Set<RoleCode> wanted) {
        roles.clear();
        roles.addAll(wanted);
    }

    public UserId id() {
        return id;
    }

    public Email email() {
        return email;
    }

    public String displayName() {
        return displayName;
    }

    public String passwordHash() {
        return passwordHash;
    }

    public boolean passwordChangeRequired() {
        return passwordChangeRequired;
    }

    public boolean enabled() {
        return enabled;
    }

    /** In the order of {@link RoleCode}. */
    public Set<RoleCode> roles() {
        return Collections.unmodifiableSet(EnumSet.copyOf(roles));
    }

    public @Nullable Instant lastLoginAt() {
        return lastLoginAt;
    }

    public long version() {
        return version;
    }

    /** The id only: this ends up in logs. */
    @Override
    public String toString() {
        return "User[id=" + id.value() + "]";
    }
}
