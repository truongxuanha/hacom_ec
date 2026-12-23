package vn.oks.identity.application.command;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import vn.oks.identity.domain.UserId;

class LogoutTests {

    private final RecordingAudit audit = new RecordingAudit();

    @Test
    void auditsTheLogoutOfThatUser() {
        UserId id = UserId.newId();

        new Logout(audit).execute(id);

        assertThat(audit.recorded).hasSize(1);
        assertThat(audit.recorded.getFirst().actor()).isEqualTo(id.value());
        assertThat(audit.recorded.getFirst().entry().action()).isEqualTo("identity.logout");
        assertThat(audit.recorded.getFirst().entry().entityType()).isEqualTo("user");
        assertThat(audit.recorded.getFirst().entry().entityId())
                .isEqualTo(id.value().toString());
    }
}
