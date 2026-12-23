package vn.oks.identity.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class ValueObjectTests {

    /** Time-ordered ids keep the primary key index compact. */
    @Test
    void aNewUserIdIsAVersion7Uuid() {
        assertThat(UserId.newId().value().version()).isEqualTo(7);
        assertThat(UserId.newId()).isNotEqualTo(UserId.newId());
    }

    /** The database stores these names, and the seed data lists them. */
    @Test
    void roleCodesAreStable() {
        assertThat(RoleCode.values())
                .extracting(Enum::name)
                .containsExactly("ADMINISTRATOR", "PRODUCT_MANAGER", "CONTENT_EDITOR", "CONTENT_APPROVER", "SALES");
    }

    @Test
    void aPermissionIsAModuleAndAnAction() {
        assertThat(new Permission("identity:manage").code()).isEqualTo("identity:manage");
        assertThat(new Permission("search-index:rebuild").code()).isEqualTo("search-index:rebuild");
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "identity", "identity:", ":manage", "Identity:manage", "identity:manage ", "a:b:c"})
    void rejectsAPermissionOfAnotherShape(String code) {
        assertThatThrownBy(() -> new Permission(code)).isInstanceOf(IllegalArgumentException.class);
    }
}
