package vn.oks.fixtures;

import io.swagger.v3.oas.annotations.Hidden;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import java.net.URI;
import java.time.Duration;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.jooq.DSLContext;
import org.jooq.Field;
import org.jooq.Table;
import org.jooq.impl.DSL;
import org.jooq.impl.SQLDataType;
import org.jspecify.annotations.Nullable;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.RequestEntity;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Component;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import vn.oks.platform.idempotency.Idempotent;
import vn.oks.shared.error.DomainException;
import vn.oks.shared.error.PlatformErrorCode;

/**
 * Idempotent form submissions for the tests of {@link Idempotent}. Every execution writes a row to
 * {@code platform.idempotency_probe} (created by the tests), so duplicates and rollbacks are visible.
 */
@Profile("fixtures")
@Hidden
@RestController
public class IdempotentEchoFixtureController {

    private static final String ECHO = "/api/v1/_fixtures/idempotent-echo";

    private static final Table<?> PROBE = DSL.table(DSL.name("platform", "idempotency_probe"));
    private static final Field<UUID> PROBE_ID =
            DSL.field(DSL.name("platform", "idempotency_probe", "id"), SQLDataType.UUID);
    private static final Field<String> PROBE_NAME =
            DSL.field(DSL.name("platform", "idempotency_probe", "name"), SQLDataType.CLOB);

    record EchoRequest(@NotBlank String name) {}

    public record Echo(UUID id, String name) {}

    /** Lets a test count the executions and hold one inside its transaction while it sends a duplicate. */
    @Profile("fixtures")
    @Component
    public static class Gate {

        private final AtomicInteger executions = new AtomicInteger();
        private final AtomicReference<@Nullable Runnable> nextExecution = new AtomicReference<>();

        /** Runs the action once, inside the transaction of the next request, after its business write. */
        public void onNextExecution(Runnable action) {
            nextExecution.set(action);
        }

        public int executions() {
            return executions.get();
        }

        public void reset() {
            executions.set(0);
            nextExecution.set(null);
        }

        private void pass() {
            executions.incrementAndGet();
            Runnable action = nextExecution.getAndSet(null);
            if (action != null) {
                action.run();
            }
        }
    }

    private final DSLContext dsl;
    private final Gate gate;
    private final Duration delay;

    IdempotentEchoFixtureController(DSLContext dsl, Gate gate, @Value("${fixtures.echo.delay:0ms}") Duration delay) {
        this.dsl = dsl;
        this.gate = gate;
        this.delay = delay;
    }

    /** A media type of its own, which a replay cannot guess: it is neither the default of the converter nor a fixed one. */
    public static final MediaType VENDOR_JSON = MediaType.parseMediaType("application/vnd.oks.echo+json");

    /** A header that no client needs again on a replay: the test of the allowlist looks for it. */
    public static final String PRIVATE_HEADER = "X-Fixture-Private";

    /**
     * The name steers the outcome: {@code fail} throws after writing, {@code refused} returns a 409 as a value,
     * {@code empty} returns a 204 without body and {@code vendor} answers with the media type {@link #VENDOR_JSON}.
     * Every 201 carries an {@code ETag} (the id of the row) and a {@link #PRIVATE_HEADER}.
     */
    @Idempotent
    @PostMapping(ECHO)
    ResponseEntity<Echo> echo(@Valid @RequestBody EchoRequest request) {
        Echo echo = write(request.name());
        return switch (echo.name()) {
            case "fail" -> throw new DomainException(PlatformErrorCode.CONFLICT, "The fixture was told to fail.");
            case "refused" -> ResponseEntity.status(HttpStatus.CONFLICT).body(echo);
            case "empty" -> ResponseEntity.noContent().build();
            case "vendor" -> created(echo).contentType(VENDOR_JSON).body(echo);
            default -> created(echo).body(echo);
        };
    }

    private static ResponseEntity.BodyBuilder created(Echo echo) {
        return ResponseEntity.created(URI.create(ECHO + "/" + echo.id()))
                .eTag(echo.id().toString())
                .header(PRIVATE_HEADER, echo.id().toString());
    }

    /** A second endpoint, with a path variable and a body whose member order the client chooses. */
    @Idempotent
    @PostMapping(ECHO + "/{target}/notes")
    ResponseEntity<Echo> note(@PathVariable String target, @RequestBody Map<String, Object> note) {
        Echo echo = write(target);
        return ResponseEntity.status(HttpStatus.CREATED).body(echo);
    }

    /** Misuse: the response of an {@code @Idempotent} method has to be a {@code ResponseEntity}. */
    @Idempotent
    @PostMapping("/api/v1/_fixtures/idempotent-echo-unsupported")
    Echo unsupported(@RequestBody EchoRequest request) {
        return write(request.name());
    }

    /** Misuse: only an {@code @RequestBody} argument tells two requests apart, not a body taken in another way. */
    @Idempotent
    @PostMapping("/api/v1/_fixtures/idempotent-echo-entity")
    ResponseEntity<Echo> entity(HttpEntity<EchoRequest> request) {
        return ResponseEntity.ok(write("entity"));
    }

    @Idempotent
    @PostMapping("/api/v1/_fixtures/idempotent-echo-request-entity")
    ResponseEntity<Echo> requestEntity(RequestEntity<EchoRequest> request) {
        return ResponseEntity.ok(write("request-entity"));
    }

    @Idempotent
    @PostMapping("/api/v1/_fixtures/idempotent-echo-part")
    ResponseEntity<Echo> part(@RequestPart("request") EchoRequest request) {
        return ResponseEntity.ok(write(request.name()));
    }

    private Echo write(String name) {
        Echo echo = new Echo(UUID.randomUUID(), name);
        dsl.insertInto(PROBE)
                .set(PROBE_ID, echo.id())
                .set(PROBE_NAME, echo.name())
                .execute();
        gate.pass();
        try {
            Thread.sleep(delay);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted while holding the request", e);
        }
        return echo;
    }
}
