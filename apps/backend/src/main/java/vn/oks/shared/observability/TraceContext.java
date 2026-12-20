package vn.oks.shared.observability;

import java.util.Optional;

/** The trace id of the current request or job, for records that have to be matched with traces and logs. */
public interface TraceContext {

    /** The id of the span active on the calling thread, or empty outside a traced scope. */
    Optional<String> current();
}
