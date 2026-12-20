package vn.oks.identity.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class CurrentUserViewTests {

    @Test
    void itsRolesAndPermissionsCannotChange() {
        List<String> roles = new ArrayList<>(List.of("SALES"));
        List<String> permissions = new ArrayList<>(List.of("quotation:manage"));

        CurrentUserView view = new CurrentUserView(UUID.randomUUID(), "a@oks.vn", "An", roles, permissions, false);
        roles.add("ADMINISTRATOR");
        permissions.add("identity:manage");

        assertThat(view.roles()).containsExactly("SALES");
        assertThat(view.permissions()).containsExactly("quotation:manage");
        assertThatThrownBy(() -> view.permissions().add("identity:manage"))
                .isInstanceOf(UnsupportedOperationException.class);
    }
}
