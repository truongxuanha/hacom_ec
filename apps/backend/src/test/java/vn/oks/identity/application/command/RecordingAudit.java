package vn.oks.identity.application.command;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.BooleanSupplier;
import org.jspecify.annotations.Nullable;
import vn.oks.shared.audit.AuditEntry;
import vn.oks.shared.audit.AuditRecorder;

/** Keeps what was recorded, with the actor that was named. */
final class RecordingAudit implements AuditRecorder {

    record Recorded(@Nullable UUID actor, AuditEntry entry) {}

    final List<Recorded> recorded = new ArrayList<>();

    /** When set, recording fails with it (as a database that is down would). */
    @Nullable
    RuntimeException failWith;

    /** How many were recorded while the transaction was not open. */
    int outsideTransaction;

    private final BooleanSupplier transactionOpen;

    RecordingAudit() {
        this(() -> true);
    }

    RecordingAudit(BooleanSupplier transactionOpen) {
        this.transactionOpen = transactionOpen;
    }

    @Override
    public void record(AuditEntry entry) {
        throw new AssertionError("A sign-in has no signed-in user: the actor has to be named with recordAs");
    }

    @Override
    public void recordAs(@Nullable UUID actorId, AuditEntry entry) {
        if (failWith != null) {
            throw failWith;
        }
        if (!transactionOpen.getAsBoolean()) {
            outsideTransaction++;
        }
        recorded.add(new Recorded(actorId, entry));
    }
}
