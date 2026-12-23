package vn.oks.identity.adapter.out.persistence;

import static org.assertj.core.api.Assertions.assertThat;
import static vn.oks.jooq.identity.Tables.PERMISSIONS;
import static vn.oks.jooq.identity.Tables.ROLES;
import static vn.oks.jooq.identity.Tables.ROLE_PERMISSIONS;

import java.util.Arrays;
import org.jooq.DSLContext;
import org.jooq.impl.DSL;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import vn.oks.identity.domain.Permission;
import vn.oks.identity.domain.RoleCode;

@IdentityPersistenceTest
class SeedDataTests {

    @Autowired
    private DSLContext dsl;

    /** Holds the rule when a later migration adds a permission. */
    @Test
    void administratorHasEveryPermission() {
        assertThat(dsl.fetchCount(DSL.selectFrom(PERMISSIONS)
                        .whereNotExists(DSL.selectOne()
                                .from(ROLE_PERMISSIONS)
                                .where(ROLE_PERMISSIONS.ROLE_CODE.eq(RoleCode.ADMINISTRATOR.name()))
                                .and(ROLE_PERMISSIONS.PERMISSION_CODE.eq(PERMISSIONS.CODE)))))
                .isZero();
    }

    @Test
    void theStoredRolesAreTheOnesTheCodeKnows() {
        assertThat(dsl.select(ROLES.CODE).from(ROLES).fetch(ROLES.CODE))
                .containsExactlyInAnyOrderElementsOf(
                        Arrays.stream(RoleCode.values()).map(RoleCode::name).toList());
    }

    @Test
    void theFoundationPermissionsAreSeeded() {
        var codes = dsl.select(PERMISSIONS.CODE).from(PERMISSIONS).fetch(PERMISSIONS.CODE);

        assertThat(codes)
                .contains(
                        "identity:manage",
                        "catalog:read",
                        "catalog:write",
                        "content:write",
                        "content:publish",
                        "quotation:manage");
        assertThat(codes)
                .allSatisfy(code -> assertThat(new Permission(code).code()).isEqualTo(code));
    }

    @Test
    void theOtherRolesHaveNoPermissionsYet() {
        assertThat(dsl.fetchCount(DSL.selectFrom(ROLE_PERMISSIONS)
                        .where(ROLE_PERMISSIONS.ROLE_CODE.ne(RoleCode.ADMINISTRATOR.name()))))
                .isZero();
    }
}
