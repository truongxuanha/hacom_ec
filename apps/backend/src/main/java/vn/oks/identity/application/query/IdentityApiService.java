package vn.oks.identity.application.query;

import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.oks.identity.IdentityApi;
import vn.oks.identity.application.port.out.UserQueries;
import vn.oks.identity.domain.UserId;

@Service
class IdentityApiService implements IdentityApi {

    private final UserQueries users;

    IdentityApiService(UserQueries users) {
        this.users = users;
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<UserSummary> findUser(UUID id) {
        return users.summary(new UserId(id));
    }
}
