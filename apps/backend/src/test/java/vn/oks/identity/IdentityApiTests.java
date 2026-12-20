package vn.oks.identity;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;
import vn.oks.TestcontainersConfiguration;
import vn.oks.identity.application.port.out.UserRepository;
import vn.oks.identity.domain.Email;
import vn.oks.identity.domain.User;
import vn.oks.identity.domain.UserId;

@SpringBootTest
@ActiveProfiles("api")
@Import(TestcontainersConfiguration.class)
class IdentityApiTests {

    @Autowired
    private IdentityApi identity;

    @Autowired
    private UserRepository users;

    @Test
    @Transactional
    void findsTheUserOtherModulesAskAbout() {
        User user = User.createBootstrapAdmin(
                UserId.newId(), Email.of("api-" + UUID.randomUUID() + "@oks.vn"), "Admin", "{argon2}hash");
        users.insert(user);

        assertThat(identity.findUser(user.id().value()))
                .contains(new IdentityApi.UserSummary(
                        user.id().value(), user.email().value(), "Admin"));
        assertThat(identity.findUser(UUID.randomUUID())).isEmpty();
    }
}
