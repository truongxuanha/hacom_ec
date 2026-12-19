package vn.oks.platform.observability;

import io.micrometer.tracing.Span;
import io.micrometer.tracing.Tracer;
import java.util.Optional;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;

/**
 * Reads the trace id of the current request or job, so error responses, audit records and logs can quote the same id
 * that the tracing backend shows.
 * <p>
 * The tracer is looked up lazily: when tracing is turned off ({@code management.tracing.enabled=false}) there is no
 * trace id and {@link #current()} is empty instead of the application failing to start.
 */
@Component
public class TraceIds {

    private final ObjectProvider<Tracer> tracer;

    public TraceIds(ObjectProvider<Tracer> tracer) {
        this.tracer = tracer;
    }

    /**
     * The id of the span active on the calling thread, as 32 lowercase hex characters, or empty outside a traced scope.
     */
    public Optional<String> current() {
        Tracer available = tracer.getIfAvailable();
        if (available == null) {
            return Optional.empty();
        }
        Span span = available.currentSpan();
        if (span == null) {
            return Optional.empty();
        }
        // The no-op tracer (tracing switched off) reports an active span with an empty trace id.
        String traceId = span.context().traceId();
        return traceId.isBlank() ? Optional.empty() : Optional.of(traceId);
    }
}
