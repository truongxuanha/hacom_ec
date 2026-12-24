package vn.oks.identity.adapter.out.persistence;

import static vn.oks.jooq.identity.Tables.USERS;
import static vn.oks.jooq.identity.Tables.USER_ROLES;

import java.time.Clock;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;
import org.jooq.Condition;
import org.jooq.DSLContext;
import org.jooq.Field;
import org.jooq.Record1;
import org.jooq.impl.DSL;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import vn.oks.identity.application.port.out.UserRepository;
import vn.oks.identity.domain.Email;
import vn.oks.identity.domain.RoleCode;
import vn.oks.identity.domain.User;
import vn.oks.identity.domain.UserId;
import vn.oks.jooq.identity.tables.records.UserRolesRecord;
import vn.oks.platform.persistence.ChildRowsSynchronizer;
import vn.oks.platform.persistence.CurrentActor;
import vn.oks.shared.error.DomainException;
import vn.oks.shared.error.PlatformErrorCode;

@Repository
class JooqUserRepository implements UserRepository {

    /** Key of the PostgreSQL advisory lock held while the first administrator is created. */
    private static final long BOOTSTRAP_LOCK = 7_100_001;

    private final DSLContext dsl;
    private final Clock clock;

    JooqUserRepository(DSLContext dsl, Clock clock) {
        this.dsl = dsl;
        this.clock = clock;
    }

    @Override
    public Optional<User> findById(UserId id) {
        return find(USERS.ID.eq(id.value()));
    }

    @Override
    public Optional<User> findByEmail(Email email) {
        return find(USERS.EMAIL.eq(email.value()));
    }

    @Override
    public boolean anyUserExists() {
        return dsl.fetchExists(USERS);
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void lockBootstrap() {
        dsl.execute("select pg_advisory_xact_lock(?)", BOOTSTRAP_LOCK);
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void insert(User user) {
        OffsetDateTime now = atUtc(clock.instant());
        UUID actor = CurrentActor.id();
        dsl.insertInto(USERS)
                .set(USERS.ID, user.id().value())
                .set(USERS.EMAIL, user.email().value())
                .set(USERS.DISPLAY_NAME, user.displayName())
                .set(USERS.PASSWORD_HASH, user.passwordHash())
                .set(USERS.PASSWORD_CHANGE_REQUIRED, user.passwordChangeRequired())
                .set(USERS.ENABLED, user.enabled())
                .set(USERS.LAST_LOGIN_AT, lastLogin(user))
                .set(USERS.VERSION, user.version())
                .set(USERS.CREATED_AT, now)
                .set(USERS.UPDATED_AT, now)
                .set(USERS.CREATED_BY, actor)
                .set(USERS.UPDATED_BY, actor)
                .execute();
        syncRoles(user);
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void update(User user) {
        // The version in the condition is the lock: of two changes made to the same reading, the second finds no row.
        int updated = dsl.update(USERS)
                .set(USERS.EMAIL, user.email().value())
                .set(USERS.DISPLAY_NAME, user.displayName())
                .set(USERS.PASSWORD_HASH, user.passwordHash())
                .set(USERS.PASSWORD_CHANGE_REQUIRED, user.passwordChangeRequired())
                .set(USERS.ENABLED, user.enabled())
                .set(USERS.VERSION, user.version() + 1)
                .set(USERS.UPDATED_AT, atUtc(clock.instant()))
                .set(USERS.UPDATED_BY, CurrentActor.id())
                .where(USERS.ID.eq(user.id().value()))
                .and(USERS.VERSION.eq(user.version()))
                .execute();
        if (updated == 0) {
            throw new DomainException(
                    PlatformErrorCode.PRECONDITION_FAILED, "The user was changed in the meantime; read it again");
        }
        syncRoles(user);
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void recordLogin(UserId id, Instant at) {
        OffsetDateTime when = atUtc(at);
        dsl.update(USERS)
                .set(USERS.LAST_LOGIN_AT, when)
                .where(USERS.ID.eq(id.value()))
                .and(USERS.LAST_LOGIN_AT.isNull().or(USERS.LAST_LOGIN_AT.lt(when)))
                .execute();
    }

    /** The role codes of the user row of the surrounding query, read with it in one statement. */
    static Field<List<String>> roleCodesOfUser() {
        return DSL.multiset(DSL.select(USER_ROLES.ROLE_CODE).from(USER_ROLES).where(USER_ROLES.USER_ID.eq(USERS.ID)))
                .convertFrom(rows -> rows.map(Record1::value1));
    }

    private Optional<User> find(Condition condition) {
        Field<List<String>> roleCodes = roleCodesOfUser();
        return dsl.select(
                        USERS.ID,
                        USERS.EMAIL,
                        USERS.DISPLAY_NAME,
                        USERS.PASSWORD_HASH,
                        USERS.PASSWORD_CHANGE_REQUIRED,
                        USERS.ENABLED,
                        USERS.LAST_LOGIN_AT,
                        USERS.VERSION,
                        roleCodes)
                .from(USERS)
                .where(condition)
                .fetchOptional(row -> {
                    OffsetDateTime lastLoginAt = row.get(USERS.LAST_LOGIN_AT);
                    return User.restore(
                            new UserId(row.get(USERS.ID)),
                            new Email(row.get(USERS.EMAIL)),
                            row.get(USERS.DISPLAY_NAME),
                            row.get(USERS.PASSWORD_HASH),
                            row.get(USERS.PASSWORD_CHANGE_REQUIRED),
                            row.get(USERS.ENABLED),
                            row.get(roleCodes).stream().map(RoleCode::valueOf).collect(Collectors.toSet()),
                            lastLoginAt == null ? null : lastLoginAt.toInstant(),
                            row.get(USERS.VERSION));
                });
    }

    private void syncRoles(User user) {
        List<UserRolesRecord> wanted = user.roles().stream()
                .map(role -> {
                    UserRolesRecord row = new UserRolesRecord();
                    row.set(USER_ROLES.USER_ID, user.id().value());
                    row.set(USER_ROLES.ROLE_CODE, role.name());
                    return row;
                })
                .toList();
        ChildRowsSynchronizer.sync(
                dsl,
                USER_ROLES,
                USER_ROLES.USER_ID.eq(user.id().value()),
                List.of(USER_ROLES.USER_ID, USER_ROLES.ROLE_CODE),
                wanted);
    }

    private static @Nullable OffsetDateTime lastLogin(User user) {
        Instant at = user.lastLoginAt();
        return at == null ? null : atUtc(at);
    }

    private static OffsetDateTime atUtc(Instant instant) {
        return instant.atOffset(ZoneOffset.UTC);
    }
}
