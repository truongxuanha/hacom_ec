package vn.oks.identity.application.command;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.oks.identity.domain.UserId;
import vn.oks.shared.audit.AuditEntry;
import vn.oks.shared.audit.AuditRecorder;

/** Records that a user signed out. Ending the session is the web layer's: it owns the session. */
@Service
public class Logout {

    private final AuditRecorder audit;

    public Logout(AuditRecorder audit) {
        this.audit = audit;
    }

    @Transactional
    public void execute(UserId userId) {
        audit.recordAs(
                userId.value(),
                new AuditEntry("identity.logout", "user", userId.value().toString(), null));
    }
}
