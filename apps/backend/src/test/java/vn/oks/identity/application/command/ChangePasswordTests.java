package vn.oks.identity.application.command;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;
import vn.oks.identity.application.command.RecordingAudit.Recorded;
import vn.oks.identity.application.port.out.SessionRevoker;
import vn.oks.identity.domain.Email;
import vn.oks.identity.domain.IdentityErrorCode;
import vn.oks.identity.domain.RoleCode;
import vn.oks.identity.domain.User;
import vn.oks.identity.domain.UserId;
import vn.oks.shared.error.DomainException;
import vn.oks.shared.error.PlatformErrorCode;

/** The ports are small fakes written for these tests: the use case is what is under test, not the storage. */
class ChangePasswordTests {

    private static final String CURRENT = "correct horse battery";
    private static final String NEW = "another long passphrase";

    private final TransactionProbe transaction = new TransactionProbe();
    private final InMemoryUsers users = new InMemoryUsers(transaction);
    private final PlainHasher hasher = new PlainHasher(transaction);
    private final RecordingRevoker revoker = new RecordingRevoker(transaction);
    private final RecordingAudit audit = new RecordingAudit(() -> transaction.open);
    private final ChangePassword change = new ChangePassword(users, hasher, revoker, audit, transaction);

    private final User user = users.add(User.restore(
            UserId.newId(),
            Email.of("admin@oks.vn"),
            "Site Admin",
            "hash:" + CURRENT,
            true,
            true,
            Set.of(RoleCode.ADMINISTRATOR),
            null,
            4));

    @Test
    void wrongCurrentPasswordIsRejected() {
        assertThatThrownBy(() -> change.execute(user.id(), "wrong horse battery", NEW, "s-current"))
                .isInstanceOfSatisfying(
                        DomainException.class,
                        e -> assertThat(e.errorCode()).isEqualTo(IdentityErrorCode.WRONG_CURRENT_PASSWORD));

        assertNothingChanged();
    }

    @Test
    void weakNewPasswordIsRejected() {
        assertThatThrownBy(() -> change.execute(user.id(), CURRENT, "too short", "s-current"))
                .isInstanceOfSatisfying(
                        DomainException.class,
                        e -> assertThat(e.errorCode()).isEqualTo(IdentityErrorCode.WEAK_PASSWORD));

        assertNothingChanged();
    }

    @Test
    void theAddressIsNoNewPassword() {
        assertThatThrownBy(() -> change.execute(user.id(), CURRENT, "admin@oks.vn", "s-current"))
                .isInstanceOfSatisfying(
                        DomainException.class,
                        e -> assertThat(e.errorCode()).isEqualTo(IdentityErrorCode.WEAK_PASSWORD));

        assertNothingChanged();
    }

    /** The password that was handed out (the bootstrap one) must not be the one the user ends up with. */
    @Test
    void theCurrentPasswordIsNoNewPassword() {
        assertThatThrownBy(() -> change.execute(user.id(), CURRENT, CURRENT, "s-current"))
                .isInstanceOfSatisfying(DomainException.class, e -> {
                    assertThat(e.errorCode()).isEqualTo(IdentityErrorCode.WEAK_PASSWORD);
                    assertThat(e.getMessage()).contains("differ");
                });

        assertNothingChanged();
    }

    /** The same letters, composed or as a letter and its marks, are the same password. */
    @Test
    void theCurrentPasswordInAnotherCompositionIsNoNewPassword() {
        String composed = "mật khẩu của tôi";
        String decomposed = java.text.Normalizer.normalize(composed, java.text.Normalizer.Form.NFD);
        users.add(User.restore(
                user.id(),
                user.email(),
                "Site Admin",
                "hash:" + composed,
                true,
                true,
                Set.of(RoleCode.ADMINISTRATOR),
                null,
                4));

        assertThatThrownBy(() -> change.execute(user.id(), composed, decomposed, "s-current"))
                .isInstanceOfSatisfying(
                        DomainException.class,
                        e -> assertThat(e.errorCode()).isEqualTo(IdentityErrorCode.WEAK_PASSWORD));
    }

    @Test
    void successClearsFlagRevokesOtherSessionsAndAudits() {
        change.execute(user.id(), CURRENT, NEW, "s-current");

        User stored = users.stored(user.id());
        assertThat(stored.passwordHash()).isEqualTo("hash:" + NEW);
        assertThat(stored.passwordChangeRequired()).isFalse();
        assertThat(stored.version()).isEqualTo(5);
        assertThat(revoker.revoked).containsExactly(new Revocation(user.id(), "s-current"));
        assertThat(audit.recorded).hasSize(1);
        Recorded recorded = audit.recorded.getFirst();
        assertThat(recorded.actor()).isEqualTo(user.id().value());
        assertThat(recorded.entry().action()).isEqualTo("identity.password-changed");
        assertThat(recorded.entry().entityType()).isEqualTo("user");
        assertThat(recorded.entry().entityId()).isEqualTo(user.id().value().toString());
        // Whatever is in the entry, no password is.
        assertThat(String.valueOf(recorded.entry())).doesNotContain(CURRENT, NEW);
    }

    /** Hashing takes tens of milliseconds and must not hold a database connection; the writes belong together. */
    @Test
    void onlyTheWritesRunInTheTransactionAndTheRevocationComesAfterTheStore() {
        change.execute(user.id(), CURRENT, NEW, "s-current");

        assertThat(hasher.calls).containsExactly("matches@out", "hash@out");
        assertThat(users.calls).containsExactly("findById@out", "update@in");
        assertThat(revoker.calls).containsExactly("revokeAllExcept@in");
        assertThat(audit.outsideTransaction).isZero();
        assertThat(transaction.runs).isEqualTo(1);
    }

    /** A revocation that fails must not leave a new password with the old sessions alive: it fails the whole change. */
    @Test
    void aRevocationThatFailsFailsTheChangeBeforeItIsAudited() {
        revoker.failWith = new IllegalStateException("the store is down");

        assertThatThrownBy(() -> change.execute(user.id(), CURRENT, NEW, "s-current"))
                .isSameAs(revoker.failWith);

        assertThat(audit.recorded).isEmpty();
    }

    @Test
    void aPasswordNoOneCouldHaveIsWrongWithoutBeingHashed() {
        String tooLong = "x".repeat(5000);

        assertThatThrownBy(() -> change.execute(user.id(), tooLong, NEW, "s-current"))
                .isInstanceOfSatisfying(
                        DomainException.class,
                        e -> assertThat(e.errorCode()).isEqualTo(IdentityErrorCode.WRONG_CURRENT_PASSWORD));

        assertThat(hasher.calls).isEmpty();
    }

    @Test
    void aNewPasswordNoOneCouldHaveIsWeakWithoutBeingHashed() {
        String tooLong = "x".repeat(5000);

        assertThatThrownBy(() -> change.execute(user.id(), CURRENT, tooLong, "s-current"))
                .isInstanceOfSatisfying(
                        DomainException.class,
                        e -> assertThat(e.errorCode()).isEqualTo(IdentityErrorCode.WEAK_PASSWORD));

        // The current password was checked, nothing was hashed for the new one.
        assertThat(hasher.calls).containsExactly("matches@out");
    }

    @Test
    void aSessionOfAnAccountThatIsGoneIsNoSignIn() {
        UserId gone = UserId.newId();

        assertThatThrownBy(() -> change.execute(gone, CURRENT, NEW, "s-current"))
                .isInstanceOfSatisfying(
                        DomainException.class,
                        e -> assertThat(e.errorCode()).isEqualTo(PlatformErrorCode.UNAUTHENTICATED));
    }

    @Test
    void aSessionOfAnAccountThatWasSwitchedOffIsNoSignIn() {
        User off = users.add(User.restore(
                UserId.newId(),
                Email.of("off@oks.vn"),
                "Off",
                "hash:" + CURRENT,
                false,
                false,
                Set.of(RoleCode.ADMINISTRATOR),
                null,
                1));

        assertThatThrownBy(() -> change.execute(off.id(), CURRENT, NEW, "s-current"))
                .isInstanceOfSatisfying(
                        DomainException.class,
                        e -> assertThat(e.errorCode()).isEqualTo(PlatformErrorCode.UNAUTHENTICATED));

        assertThat(users.stored(off.id()).passwordHash()).isEqualTo("hash:" + CURRENT);
    }

    private void assertNothingChanged() {
        assertThat(users.stored(user.id()).passwordHash()).isEqualTo("hash:" + CURRENT);
        assertThat(users.stored(user.id()).passwordChangeRequired()).isTrue();
        assertThat(users.stored(user.id()).version()).isEqualTo(4);
        assertThat(revoker.revoked).isEmpty();
        assertThat(audit.recorded).isEmpty();
    }

    private record Revocation(UserId user, @Nullable String kept) {}

    private static final class RecordingRevoker implements SessionRevoker {
        private final TransactionProbe transaction;
        final List<Revocation> revoked = new ArrayList<>();
        final List<String> calls = new ArrayList<>();

        @Nullable
        RuntimeException failWith;

        RecordingRevoker(TransactionProbe transaction) {
            this.transaction = transaction;
        }

        @Override
        public void revokeAllExcept(UserId user, @Nullable String keepSessionId) {
            calls.add("revokeAllExcept" + (transaction.open ? "@in" : "@out"));
            if (failWith != null) {
                throw failWith;
            }
            revoked.add(new Revocation(user, keepSessionId));
        }
    }
}
