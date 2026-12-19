package vn.oks.platform.observability;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import io.micrometer.tracing.Span;
import io.micrometer.tracing.TraceContext;
import io.micrometer.tracing.Tracer;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.support.StaticListableBeanFactory;

class TraceIdsTests {

    private static final String TRACE_ID = "4bf92f3577b34da6a3ce929d0e0e4736";

    @Test
    void returnsTheTraceIdOfTheCurrentSpan() {
        Tracer tracer = tracerWithCurrentSpan(TRACE_ID);

        assertThat(traceIds(tracer).current()).contains(TRACE_ID);
    }

    @Test
    void isEmptyWhenNoSpanIsActive() {
        Tracer tracer = mock(Tracer.class);
        when(tracer.currentSpan()).thenReturn(null);

        assertThat(traceIds(tracer).current()).isEmpty();
    }

    /** Tracing switched off gives a no-op tracer whose current span has an empty trace id. */
    @Test
    void isEmptyForTheNoopTracer() {
        assertThat(traceIds(Tracer.NOOP).current()).isEmpty();
    }

    @Test
    void isEmptyWhenThereIsNoTracer() {
        ObjectProvider<Tracer> none = new StaticListableBeanFactory().getBeanProvider(Tracer.class);

        assertThat(new TraceIds(none).current()).isEmpty();
    }

    private static TraceIds traceIds(Tracer tracer) {
        ObjectProvider<Tracer> provider =
                new StaticListableBeanFactory(Map.of("tracer", tracer)).getBeanProvider(Tracer.class);
        return new TraceIds(provider);
    }

    private static Tracer tracerWithCurrentSpan(String traceId) {
        TraceContext context = mock(TraceContext.class);
        when(context.traceId()).thenReturn(traceId);
        Span span = mock(Span.class);
        when(span.context()).thenReturn(context);
        Tracer tracer = mock(Tracer.class);
        when(tracer.currentSpan()).thenReturn(span);
        return tracer;
    }
}
