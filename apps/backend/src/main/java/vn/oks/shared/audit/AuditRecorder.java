package vn.oks.shared.audit;

import java.util.UUID;
import org.jspecify.annotations.Nullable;

/** Records who did what, in the transaction of the action itself, so that both happen or neither does. */
public interface AuditRecorder {

    /** By whoever makes the current request, or by the system when nobody does. */
    void record(AuditEntry entry);

    /** For when the actor is known but not signed in, as during a sign-in. A null actor is the system. */
    void recordAs(@Nullable UUID actorId, AuditEntry entry);
}
