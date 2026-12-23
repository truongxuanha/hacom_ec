package vn.oks.platform.web;

import static org.assertj.core.api.Assertions.assertThat;

import io.micrometer.observation.Observation;
import io.micrometer.observation.ObservationRegistry;
import io.micrometer.tracing.Tracer;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.Objects;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.support.StaticListableBeanFactory;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.context.ActiveProfiles;
import tools.jackson.databind.json.JsonMapper;
import vn.oks.TestcontainersConfiguration;
import vn.oks.platform.observability.TraceIds;
import vn.oks.shared.error.PlatformErrorCode;

/** The same error body, written by filters and security handlers that Spring MVC never sees. */
@SpringBootTest
@ActiveProfiles({"api", "fixtures"})
@Import(TestcontainersConfiguration.class)
class ProblemResponsesTests {

    @Autowired
    private ProblemResponses problems;

    @Autowired
    private JsonMapper json;

    @Autowired
    private ObservationRegistry observations;

    @Autowired
    private Tracer tracer;

    @Test
    void writesAProblemWithFlatMembersAndNoTraceIdWhenThereIsNoTrace() throws IOException {
        // Built by hand: Spring Modulith wraps calls to the bean from outside the platform module in a span, so the
        // bean
        // always has a trace id here.
        TraceIds noTracer = new TraceIds(new StaticListableBeanFactory().getBeanProvider(Tracer.class));
        MockHttpServletResponse response = new MockHttpServletResponse();

        new ProblemResponses(json, noTracer)
                .write(response, PlatformErrorCode.RATE_LIMITED, "Chậm lại.", "/api/v1/products");

        assertThat(response.getStatus()).isEqualTo(429);
        assertThat(response.getContentType()).isEqualTo("application/problem+json");
        assertThat(response.getHeader("Cache-Control")).isEqualTo("no-store");
        assertThat(json.readTree(response.getContentAsByteArray())).isEqualTo(json.readTree("""
                {
                  "type": "urn:oks:error:platform.rate-limited",
                  "title": "Too many requests",
                  "status": 429,
                  "detail": "Chậm lại.",
                  "instance": "/api/v1/products",
                  "code": "platform.rate-limited"
                }
                """));
    }

    @Test
    void quotesTheTraceOfTheRequestAndLeavesOutAMissingInstance() {
        MockHttpServletResponse response = new MockHttpServletResponse();

        String traceId = Observation.createNotStarted("test.request", observations)
                .observe(() -> {
                    write(response);
                    return Objects.requireNonNull(tracer.currentSpan())
                            .context()
                            .traceId();
                });

        assertThat(traceId).matches("[0-9a-f]{32}");
        var body = json.readTree(response.getContentAsByteArray());
        assertThat(body.path("traceId").stringValue()).isEqualTo(traceId);
        assertThat(body.has("instance")).isFalse();
    }

    private void write(MockHttpServletResponse response) {
        try {
            problems.write(response, PlatformErrorCode.FORBIDDEN, "No.", null);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
