package vn.oks.identity.application.command;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;
import vn.oks.identity.application.command.RecordingAudit.Recorded;
import vn.oks.identity.domain.Email;
import vn.oks.identity.domain.IdentityErrorCode;
import vn.oks.identity.domain.RoleCode;
import vn.oks.identity.domain.User;
import vn.oks.identity.domain.UserId;
import vn.oks.shared.error.DomainException;

/** The ports are small fakes written for these tests: the use case is what is under test, not the storage. */
class BootstrapAdminTests {

    private static final String PASSWORD = "correct horse battery";

    private final TransactionProbe transaction = new TransactionProbe();
    private final InMemoryUsers users = new InMemoryUsers(transaction);
    private final PlainHasher hasher = new PlainHasher(transaction);
    private final RecordingAudit audit = new RecordingAudit(() -> transaction.open);
    private final BootstrapAdmin bootstrap = new BootstrapAdmin(users, hasher, audit, transaction);

    @Test
    void createsAdminWhenNoUsers() {
        Optional<UserId> created = bootstrap.execute("  Owner@OKS.vn ", "Site Owner", PASSWORD);

        assertThat(users.count()).isEqualTo(1);
        User admin = users.findByEmail(Email.of("owner@oks.vn")).orElseThrow();
        assertThat(created).contains(admin.id());
        assertThat(admin.email().value()).isEqualTo("owner@oks.vn");
        assertThat(admin.displayName()).isEqualTo("Site Owner");
        assertThat(admin.passwordHash()).isEqualTo("hash:" + PASSWORD);
        assertThat(admin.passwordChangeRequired()).isTrue();
        assertThat(admin.enabled()).isTrue();
        assertThat(admin.roles()).containsExactly(RoleCode.ADMINISTRATOR);
        assertThat(audit.recorded).hasSize(1);
        Recorded recorded = audit.recorded.getFirst();
        // Nobody is signed in: it is the system's entry.
        assertThat(recorded.actor()).isNull();
        assertThat(recorded.entry().action()).isEqualTo("identity.bootstrap-admin-created");
        assertThat(recorded.entry().entityType()).isEqualTo("user");
        assertThat(recorded.entry().entityId()).isEqualTo(admin.id().value().toString());
        assertThat(String.valueOf(recorded.entry())).doesNotContain(PASSWORD);
    }

    /** What decides who creates it, and what it decides on, must be one transaction. */
    @Test
    void lockCheckInsertAndAuditAreOneTransaction() {
        bootstrap.execute("owner@oks.vn", "Owner", PASSWORD);

        assertThat(users.calls).containsExactly("lockBootstrap@in", "anyUserExists@in", "insert@in");
        assertThat(audit.outsideTransaction).isZero();
        assertThat(transaction.runs).isEqualTo(1);
    }

    @Test
    void skipsWhenAUserExists() {
        users.add(User.restore(
                UserId.newId(),
                Email.of("first@oks.vn"),
                "First",
                "hash:whatever it was",
                false,
                true,
                Set.of(RoleCode.ADMINISTRATOR),
                null,
                1));
        users.calls.clear();

        Optional<UserId> created = bootstrap.execute("owner@oks.vn", "Owner", PASSWORD);

        assertThat(created).isEmpty();
        assertThat(users.count()).isEqualTo(1);
        assertThat(users.calls).containsExactly("lockBootstrap@in", "anyUserExists@in");
        assertThat(audit.recorded).isEmpty();
        // Nothing was hashed: a restart with the variables still set costs nothing.
        assertThat(hasher.calls).isEmpty();
    }

    /** The variables are often left set after the first start: whatever they hold, they are no reason to fail later. */
    @Test
    void ignoresAWeakPasswordWhenAUserExists() {
        users.add(User.restore(
                UserId.newId(),
                Email.of("first@oks.vn"),
                "First",
                "hash:x",
                false,
                true,
                Set.of(RoleCode.ADMINISTRATOR),
                null,
                1));

        assertThat(bootstrap.execute("owner@oks.vn", "Owner", "short")).isEmpty();
        assertThat(bootstrap.execute("not an address", "Owner", PASSWORD)).isEmpty();
    }

    @Test
    void rejectsWeakPassword() {
        assertThatThrownBy(() -> bootstrap.execute("owner@oks.vn", "Owner", "short"))
                .isInstanceOfSatisfying(
                        DomainException.class,
                        e -> assertThat(e.errorCode()).isEqualTo(IdentityErrorCode.WEAK_PASSWORD));

        assertThat(users.count()).isZero();
        assertThat(audit.recorded).isEmpty();
    }

    @Test
    void rejectsAPasswordThatIsTheAddress() {
        assertThatThrownBy(() -> bootstrap.execute("owner@oks.vn", "Owner", "owner@oks.vn"))
                .isInstanceOfSatisfying(
                        DomainException.class,
                        e -> assertThat(e.errorCode()).isEqualTo(IdentityErrorCode.WEAK_PASSWORD));

        assertThat(users.count()).isZero();
    }

    @Test
    void rejectsAnInvalidAddress() {
        assertThatThrownBy(() -> bootstrap.execute("owner", "Owner", PASSWORD))
                .isInstanceOfSatisfying(
                        DomainException.class,
                        e -> assertThat(e.errorCode()).isEqualTo(IdentityErrorCode.INVALID_EMAIL));

        assertThat(users.count()).isZero();
        assertThat(audit.recorded).isEmpty();
    }

    @Test
    void aBlankNameIsAdministrator() {
        bootstrap.execute("owner@oks.vn", "   ", PASSWORD);

        assertThat(users.findByEmail(Email.of("owner@oks.vn")).orElseThrow().displayName())
                .isEqualTo("Administrator");
    }

    @Test
    void theNameIsKeptWithoutItsSurroundingSpaces() {
        bootstrap.execute("owner@oks.vn", "  Site Owner ", PASSWORD);

        assertThat(users.findByEmail(Email.of("owner@oks.vn")).orElseThrow().displayName())
                .isEqualTo("Site Owner");
    }
}
