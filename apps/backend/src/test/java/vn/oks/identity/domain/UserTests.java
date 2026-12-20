package vn.oks.identity.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;
import java.util.EnumSet;
import java.util.Set;
import org.junit.jupiter.api.Test;

class UserTests {

    private final UserId id = UserId.newId();
    private final Email email = Email.of("admin@oks.vn");

    @Test
    void bootstrapAdminRequiresPasswordChange() {
        User admin = User.createBootstrapAdmin(id, email, "Administrator", "hash");

        assertThat(admin.id()).isEqualTo(id);
        assertThat(admin.email()).isEqualTo(email);
        assertThat(admin.displayName()).isEqualTo("Administrator");
        assertThat(admin.passwordHash()).isEqualTo("hash");
        assertThat(admin.roles()).containsExactly(RoleCode.ADMINISTRATOR);
        assertThat(admin.passwordChangeRequired()).isTrue();
        assertThat(admin.enabled()).isTrue();
        assertThat(admin.lastLoginAt()).isNull();
        assertThat(admin.version()).isZero();
    }

    @Test
    void changePasswordClearsTheFlag() {
        User admin = User.createBootstrapAdmin(id, email, "Administrator", "hash");

        admin.changePassword("new hash");

        assertThat(admin.passwordHash()).isEqualTo("new hash");
        assertThat(admin.passwordChangeRequired()).isFalse();
    }

    @Test
    void recordsTheLatestLogin() {
        User admin = User.createBootstrapAdmin(id, email, "Administrator", "hash");
        Instant now = Instant.parse("2026-12-20T03:00:00Z");

        admin.recordLogin(now);

        assertThat(admin.lastLoginAt()).isEqualTo(now);
    }

    @Test
    void isRestoredAsItWasStored() {
        Instant lastLogin = Instant.parse("2026-12-19T01:00:00Z");

        User stored = User.restore(
                id, email, "An", "hash", true, false, Set.of(RoleCode.SALES, RoleCode.CONTENT_EDITOR), lastLogin, 7);

        assertThat(stored.id()).isEqualTo(id);
        assertThat(stored.email()).isEqualTo(email);
        assertThat(stored.displayName()).isEqualTo("An");
        assertThat(stored.passwordHash()).isEqualTo("hash");
        assertThat(stored.passwordChangeRequired()).isTrue();
        assertThat(stored.enabled()).isFalse();
        assertThat(stored.roles()).containsExactly(RoleCode.CONTENT_EDITOR, RoleCode.SALES);
        assertThat(stored.lastLoginAt()).isEqualTo(lastLogin);
        assertThat(stored.version()).isEqualTo(7);
    }

    @Test
    void itsRolesChangeOnlyThroughIt() {
        User user = User.createBootstrapAdmin(id, email, "Administrator", "hash");
        Set<RoleCode> wanted = EnumSet.of(RoleCode.ADMINISTRATOR, RoleCode.SALES);

        user.assignRoles(wanted);
        wanted.clear();

        assertThat(user.roles()).containsExactly(RoleCode.ADMINISTRATOR, RoleCode.SALES);
        assertThatThrownBy(() -> user.roles().add(RoleCode.CONTENT_APPROVER))
                .isInstanceOf(UnsupportedOperationException.class);
        user.assignRoles(Set.of());
        assertThat(user.roles()).isEmpty();
    }

    /** A log line with a user in it must not carry the password hash. */
    @Test
    void itsTextCarriesNoPasswordHash() {
        User user = User.createBootstrapAdmin(id, email, "Administrator", "secret-hash");

        assertThat(user.toString()).doesNotContain("secret-hash");
    }
}
