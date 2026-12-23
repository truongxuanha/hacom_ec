package vn.oks.identity.application.query;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import vn.oks.identity.IdentityApi;
import vn.oks.identity.application.CurrentUserView;
import vn.oks.identity.application.port.out.UserQueries;
import vn.oks.identity.domain.UserId;
import vn.oks.shared.error.DomainException;
import vn.oks.shared.error.PlatformErrorCode;

class GetCurrentUserTests {

    private final UserId known = UserId.newId();
    private final CurrentUserView view = new CurrentUserView(
            known.value(), "admin@oks.vn", "Admin", List.of("ADMINISTRATOR"), List.of("identity:manage"), false);

    private final GetCurrentUser query = new GetCurrentUser(new UserQueries() {
        @Override
        public Optional<CurrentUserView> currentUser(UserId id) {
            return id.equals(known) ? Optional.of(view) : Optional.empty();
        }

        @Override
        public Optional<IdentityApi.UserSummary> summary(UserId id) {
            throw new AssertionError("not used");
        }
    });

    @Test
    void returnsTheUserAsRead() {
        assertThat(query.execute(known)).isEqualTo(view);
    }

    /** A session whose user is gone is no longer a login. */
    @Test
    void aMissingUserIsNotAuthenticated() {
        assertThatThrownBy(() -> query.execute(new UserId(UUID.randomUUID())))
                .isInstanceOfSatisfying(
                        DomainException.class,
                        e -> assertThat(e.errorCode()).isEqualTo(PlatformErrorCode.UNAUTHENTICATED));
    }
}
