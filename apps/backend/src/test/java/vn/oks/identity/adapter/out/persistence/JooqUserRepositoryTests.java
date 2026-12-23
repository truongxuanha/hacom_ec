package vn.oks.identity.adapter.out.persistence;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static vn.oks.identity.adapter.out.persistence.IdentityPersistenceTest.NOW;
import static vn.oks.jooq.identity.Tables.USERS;
import static vn.oks.jooq.identity.Tables.USER_ROLES;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.jooq.DSLContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.security.authentication.TestingAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.context.transaction.TestTransaction;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import vn.oks.identity.IdentityApi;
import vn.oks.identity.application.CurrentUserView;
import vn.oks.identity.application.port.out.UserQueries;
import vn.oks.identity.application.port.out.UserRepository;
import vn.oks.identity.domain.Email;
import vn.oks.identity.domain.RoleCode;
import vn.oks.identity.domain.User;
import vn.oks.identity.domain.UserId;
import vn.oks.shared.error.DomainException;
import vn.oks.shared.error.PlatformErrorCode;
import vn.oks.testsupport.TestContainers;

@IdentityPersistenceTest
class JooqUserRepositoryTests {

    @Autowired
    private UserRepository users;

    @Autowired
    private UserQueries queries;

    @Autowired
    private DSLContext dsl;

    @AfterEach
    void signOut() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void insertThenFindByEmail() {
        User user = admin();

        users.insert(user);

        assertThat(users.findByEmail(user.email()))
                .get()
                .usingRecursiveComparison()
                .isEqualTo(user);
        assertThat(users.findById(user.id())).get().usingRecursiveComparison().isEqualTo(user);
    }

    @Test
    void findsNobodyByAnUnknownAddressOrId() {
        users.insert(admin());

        assertThat(users.findByEmail(Email.of("nobody-" + UUID.randomUUID() + "@oks.vn")))
                .isEmpty();
        assertThat(users.findById(UserId.newId())).isEmpty();
    }

    @Test
    void updateStoresEveryChangeAndRaisesTheVersion() {
        User user = admin();
        users.insert(user);

        user.changePassword("{argon2}new");
        users.update(user);

        User stored = users.findById(user.id()).orElseThrow();
        assertThat(stored).usingRecursiveComparison().ignoringFields("version").isEqualTo(user);
        assertThat(stored.version()).isEqualTo(1);
    }

    /** A sign-in is not an edit: whoever holds the user's ETag must not be turned away because that user signed in. */
    @Test
    void recordLoginStoresOnlyTheTimeOfTheLogin() {
        User user = admin();
        users.insert(user);
        User beforeTheLogin = users.findById(user.id()).orElseThrow();
        UUID editor = UUID.randomUUID();
        var longAgo = NOW.minusSeconds(3600).atOffset(ZoneOffset.UTC);
        dsl.update(USERS)
                .set(USERS.UPDATED_AT, longAgo)
                .set(USERS.UPDATED_BY, editor)
                .where(USERS.ID.eq(user.id().value()))
                .execute();

        users.recordLogin(user.id(), NOW.minusSeconds(60));

        var stored = dsl.selectFrom(USERS).where(USERS.ID.eq(user.id().value())).fetchSingle();
        assertThat(stored.getLastLoginAt().toInstant()).isEqualTo(NOW.minusSeconds(60));
        assertThat(stored.getVersion()).isZero();
        assertThat(stored.getUpdatedAt().toInstant()).isEqualTo(longAgo.toInstant());
        assertThat(stored.getUpdatedBy()).isEqualTo(editor);
        // An update made from a reading taken before the login still goes through.
        beforeTheLogin.changePassword("{argon2}new");
        users.update(beforeTheLogin);
        assertThat(users.findById(user.id()).orElseThrow().version()).isEqualTo(1);
    }

    @Test
    void recordLoginNeverMovesTheLastLoginBack() {
        User user = admin();
        users.insert(user);

        users.recordLogin(user.id(), NOW);
        users.recordLogin(user.id(), NOW.minusSeconds(30));

        assertThat(users.findById(user.id()).orElseThrow().lastLoginAt()).isEqualTo(NOW);
    }

    /** The last login belongs to {@code recordLogin}: an update made from an older reading must not take it back. */
    @Test
    void updateLeavesTheLastLoginAlone() {
        User user = admin();
        users.insert(user);
        User olderReading = users.findById(user.id()).orElseThrow();
        users.recordLogin(user.id(), NOW.minusSeconds(60));

        olderReading.changePassword("{argon2}new");
        users.update(olderReading);

        assertThat(users.findById(user.id()).orElseThrow().lastLoginAt()).isEqualTo(NOW.minusSeconds(60));
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void recordLoginNeedsTheCallersTransaction() {
        assertThatThrownBy(() -> users.recordLogin(UserId.newId(), NOW))
                .isInstanceOf(IllegalTransactionStateException.class);
    }

    @Test
    void updateIncrementsVersionAndSyncsRoles() {
        User user = admin();
        users.insert(user);

        user.assignRoles(Set.of(RoleCode.ADMINISTRATOR, RoleCode.SALES));
        users.update(user);

        assertThat(storedRoles(user)).containsExactlyInAnyOrder("ADMINISTRATOR", "SALES");

        User again = users.findById(user.id()).orElseThrow();
        assertThat(again.version()).isEqualTo(1);
        again.assignRoles(Set.of(RoleCode.SALES));
        users.update(again);

        assertThat(storedRoles(user)).containsExactly("SALES");
        assertThat(users.findById(user.id()).orElseThrow().version()).isEqualTo(2);
    }

    @Test
    void staleUpdateThrowsPreconditionFailed() {
        User user = admin();
        users.insert(user);
        User first = users.findById(user.id()).orElseThrow();
        User second = users.findById(user.id()).orElseThrow();

        first.changePassword("{argon2}first");
        users.update(first);
        second.changePassword("{argon2}second");
        second.assignRoles(Set.of(RoleCode.SALES));

        assertThatThrownBy(() -> users.update(second))
                .isInstanceOfSatisfying(
                        DomainException.class,
                        e -> assertThat(e.errorCode()).isEqualTo(PlatformErrorCode.PRECONDITION_FAILED));
        assertThat(users.findById(user.id()).orElseThrow().passwordHash()).isEqualTo("{argon2}first");
        assertThat(storedRoles(user)).containsExactly("ADMINISTRATOR");
    }

    @Test
    void remembersWhoCreatedAndWhoLastChangedAUser() {
        UUID creator = UUID.randomUUID();
        UUID editor = UUID.randomUUID();
        User user = admin();

        signInAs(creator);
        users.insert(user);

        var created =
                dsl.selectFrom(USERS).where(USERS.ID.eq(user.id().value())).fetchSingle();
        assertThat(created.getCreatedBy()).isEqualTo(creator);
        assertThat(created.getUpdatedBy()).isEqualTo(creator);
        assertThat(created.getCreatedAt().toInstant()).isEqualTo(NOW);
        assertThat(created.getUpdatedAt().toInstant()).isEqualTo(NOW);

        var longAgo = NOW.minusSeconds(3600).atOffset(ZoneOffset.UTC);
        dsl.update(USERS)
                .set(USERS.CREATED_AT, longAgo)
                .set(USERS.UPDATED_AT, longAgo)
                .where(USERS.ID.eq(user.id().value()))
                .execute();
        signInAs(editor);
        user.changePassword("{argon2}new");
        users.update(user);

        var changed =
                dsl.selectFrom(USERS).where(USERS.ID.eq(user.id().value())).fetchSingle();
        assertThat(changed.getCreatedBy()).isEqualTo(creator);
        assertThat(changed.getCreatedAt().toInstant()).isEqualTo(longAgo.toInstant());
        assertThat(changed.getUpdatedBy()).isEqualTo(editor);
        assertThat(changed.getUpdatedAt().toInstant()).isEqualTo(NOW);
    }

    @Test
    void twoUsersCannotShareAnAddress() {
        User user = admin();
        users.insert(user);
        User twin = User.createBootstrapAdmin(UserId.newId(), user.email(), "Twin", "{argon2}hash");

        assertThatThrownBy(() -> users.insert(twin)).isInstanceOf(DuplicateKeyException.class);
    }

    @Test
    void anyUserExistsReflectsTable() {
        // Inside the test transaction, so the rows come back afterwards.
        dsl.deleteFrom(USERS).execute();
        assertThat(users.anyUserExists()).isFalse();

        users.insert(admin());

        assertThat(users.anyUserExists()).isTrue();
    }

    @Test
    void lockBootstrapKeepsOtherInstancesOutUntilTheTransactionEnds() {
        users.lockBootstrap();

        assertThat(anotherInstanceCanTakeTheBootstrapLock()).isFalse();

        TestTransaction.end();
        assertThat(anotherInstanceCanTakeTheBootstrapLock()).isTrue();
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void writesNeedTheCallersTransaction() {
        // A user and its roles are two statements, and the bootstrap lock would be released at once.
        assertThatThrownBy(() -> users.insert(admin())).isInstanceOf(IllegalTransactionStateException.class);
        assertThatThrownBy(() -> users.update(admin())).isInstanceOf(IllegalTransactionStateException.class);
        assertThatThrownBy(() -> users.lockBootstrap()).isInstanceOf(IllegalTransactionStateException.class);
    }

    @Test
    void currentUserListsRolesAndPermissions() {
        User user = admin();
        // Declared in another order than the alphabet.
        user.assignRoles(Set.of(RoleCode.ADMINISTRATOR, RoleCode.PRODUCT_MANAGER, RoleCode.CONTENT_APPROVER));
        users.insert(user);

        assertThat(queries.currentUser(user.id()))
                .contains(new CurrentUserView(
                        user.id().value(),
                        user.email().value(),
                        "Admin",
                        List.of("ADMINISTRATOR", "CONTENT_APPROVER", "PRODUCT_MANAGER"),
                        List.of(
                                "catalog:read",
                                "catalog:write",
                                "content:publish",
                                "content:write",
                                "identity:manage",
                                "quotation:manage"),
                        true));
    }

    @Test
    void currentUserHasOnlyThePermissionsOfTheirRoles() {
        User user = admin();
        user.assignRoles(Set.of(RoleCode.SALES));
        users.insert(user);

        CurrentUserView view = queries.currentUser(user.id()).orElseThrow();

        assertThat(view.roles()).containsExactly("SALES");
        assertThat(view.permissions()).isEmpty();
    }

    /** A session that outlives the account's being switched off stops being a user at the next look. */
    @Test
    void aDisabledAccountIsNoCurrentUser() {
        User active = admin();
        users.insert(active);
        User off = User.restore(
                UserId.newId(),
                Email.of("off-" + UUID.randomUUID() + "@oks.vn"),
                "Off",
                "{argon2}hash",
                false,
                false,
                Set.of(RoleCode.ADMINISTRATOR),
                null,
                0);
        users.insert(off);

        assertThat(queries.currentUser(off.id())).isEmpty();
        assertThat(queries.currentUser(active.id())).isPresent();
        // The other modules may still name the author of something the account wrote.
        assertThat(queries.summary(off.id())).isPresent();
    }

    @Test
    void summaryHasOnlyWhatOtherModulesMayShow() {
        User user = admin();
        users.insert(user);

        assertThat(queries.summary(user.id()))
                .contains(new IdentityApi.UserSummary(
                        user.id().value(), user.email().value(), "Admin"));
        assertThat(queries.summary(UserId.newId())).isEmpty();
        assertThat(queries.currentUser(UserId.newId())).isEmpty();
    }

    /** With one user in the table, a query that forgot whose roles it reads would still be right. */
    @Test
    void eachUserGetsOnlyTheirOwnRolesAndPermissions() {
        User administrator = admin();
        users.insert(administrator);
        User seller = admin();
        seller.assignRoles(Set.of(RoleCode.SALES));
        users.insert(seller);

        CurrentUserView view = queries.currentUser(seller.id()).orElseThrow();

        assertThat(view.roles()).containsExactly("SALES");
        assertThat(view.permissions()).isEmpty();
        assertThat(users.findById(seller.id()).orElseThrow().roles()).containsExactly(RoleCode.SALES);
    }

    /** The unique constraint compares text as it is, so a row written by hand has to be normalised too. */
    @Test
    void refusesAnAddressThatIsNotLowerCase() {
        User user = admin();
        users.insert(user);

        assertThatThrownBy(() -> dsl.update(USERS)
                        .set(USERS.EMAIL, "Someone@OKS.vn")
                        .where(USERS.ID.eq(user.id().value()))
                        .execute())
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("ck_users_email_lower_case");
    }

    private static User admin() {
        return User.createBootstrapAdmin(
                UserId.newId(), Email.of("admin-" + UUID.randomUUID() + "@oks.vn"), "Admin", "{argon2}hash");
    }

    private List<String> storedRoles(User user) {
        return dsl.select(USER_ROLES.ROLE_CODE)
                .from(USER_ROLES)
                .where(USER_ROLES.USER_ID.eq(user.id().value()))
                .fetch(USER_ROLES.ROLE_CODE);
    }

    private static void signInAs(UUID userId) {
        SecurityContextHolder.getContext()
                .setAuthentication(new TestingAuthenticationToken(userId.toString(), "n/a", "ROLE_ADMINISTRATOR"));
    }

    /** On a connection of its own, as a second instance starting at the same time would. */
    private static boolean anotherInstanceCanTakeTheBootstrapLock() {
        try (Connection connection =
                        DriverManager.getConnection(TestContainers.POSTGRES.getJdbcUrl(), "oks_app", "oks_app");
                Statement statement = connection.createStatement();
                ResultSet result = statement.executeQuery("select pg_try_advisory_xact_lock(7100001)")) {
            result.next();
            return result.getBoolean(1);
        } catch (SQLException e) {
            throw new IllegalStateException(e);
        }
    }
}
