package vn.oks.identity.adapter.out.persistence;

import static vn.oks.jooq.identity.Tables.ROLE_PERMISSIONS;
import static vn.oks.jooq.identity.Tables.USERS;
import static vn.oks.jooq.identity.Tables.USER_ROLES;

import java.util.List;
import java.util.Optional;
import org.jooq.DSLContext;
import org.jooq.Field;
import org.jooq.Record1;
import org.jooq.impl.DSL;
import org.springframework.stereotype.Repository;
import vn.oks.identity.IdentityApi;
import vn.oks.identity.application.CurrentUserView;
import vn.oks.identity.application.port.out.UserQueries;
import vn.oks.identity.domain.UserId;

@Repository
class JooqUserQueries implements UserQueries {

    private final DSLContext dsl;

    JooqUserQueries(DSLContext dsl) {
        this.dsl = dsl;
    }

    @Override
    public Optional<CurrentUserView> currentUser(UserId id) {
        Field<List<String>> roles = JooqUserRepository.roleCodesOfUser();
        Field<List<String>> permissions = DSL.multiset(DSL.selectDistinct(ROLE_PERMISSIONS.PERMISSION_CODE)
                        .from(ROLE_PERMISSIONS)
                        .join(USER_ROLES)
                        .on(USER_ROLES.ROLE_CODE.eq(ROLE_PERMISSIONS.ROLE_CODE))
                        .where(USER_ROLES.USER_ID.eq(USERS.ID)))
                .convertFrom(rows -> rows.map(Record1::value1));
        return dsl.select(USERS.ID, USERS.EMAIL, USERS.DISPLAY_NAME, USERS.PASSWORD_CHANGE_REQUIRED, roles, permissions)
                .from(USERS)
                // An account that is switched off is nobody: its session, if it has one, ends here.
                .where(USERS.ID.eq(id.value()).and(USERS.ENABLED.isTrue()))
                .fetchOptional(row -> new CurrentUserView(
                        row.get(USERS.ID),
                        row.get(USERS.EMAIL),
                        row.get(USERS.DISPLAY_NAME),
                        alphabetical(row.get(roles)),
                        alphabetical(row.get(permissions)),
                        row.get(USERS.PASSWORD_CHANGE_REQUIRED)));
    }

    @Override
    public Optional<IdentityApi.UserSummary> summary(UserId id) {
        return dsl.select(USERS.ID, USERS.EMAIL, USERS.DISPLAY_NAME)
                .from(USERS)
                .where(USERS.ID.eq(id.value()))
                .fetchOptional(row -> new IdentityApi.UserSummary(row.value1(), row.value2(), row.value3()));
    }

    /** Sorted here and not in SQL, where the order would follow the collation of the database. */
    private static List<String> alphabetical(List<String> codes) {
        return codes.stream().sorted().toList();
    }
}
