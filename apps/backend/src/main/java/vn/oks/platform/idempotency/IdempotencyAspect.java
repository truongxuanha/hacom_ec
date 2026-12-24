package vn.oks.platform.idempotency;

import static java.nio.charset.StandardCharsets.UTF_8;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import jakarta.servlet.http.HttpServletRequest;
import java.security.Principal;
import java.time.Instant;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Pattern;
import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.annotation.Around;
import org.aspectj.lang.annotation.Aspect;
import org.aspectj.lang.reflect.MethodSignature;
import org.jspecify.annotations.Nullable;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.core.MethodParameter;
import org.springframework.core.io.Resource;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerMapping;
import org.springframework.web.servlet.mvc.method.annotation.StreamingResponseBody;
import tools.jackson.databind.cfg.JsonNodeFeature;
import tools.jackson.databind.json.JsonMapper;
import vn.oks.platform.security.Sha256;
import vn.oks.shared.error.DomainException;
import vn.oks.shared.error.PlatformErrorCode;

/**
 * Carries out {@link Idempotent}: claims the key, runs the controller method and stores its response, all in one
 * transaction, or answers with the stored response of an earlier request.
 * <p>
 * It has the lowest precedence, so method security on the controller method has already allowed the call when this runs.
 * A replay does not call that method, though, and so nothing it would call: a {@code @PreAuthorize} on the use case is
 * skipped on replay. The permission check of such an endpoint has to sit on the controller method or in the security
 * filter chain.
 */
@Aspect
@Component
@EnableConfigurationProperties(IdempotencyProperties.class)
class IdempotencyAspect {

    private static final String KEY_HEADER = "Idempotency-Key";

    private static final String REPLAYED_HEADER = "Idempotent-Replayed";

    /**
     * The headers of the first response that a replay repeats, besides {@code Location} (which has a column of its own).
     * An allowlist: a response can carry what must not be handed out a second time (a cookie, a token), and the
     * replay of {@code Content-Type} is what keeps a body that was not the default JSON the same.
     */
    private static final List<String> REPLAYED_HEADERS = List.of(HttpHeaders.ETAG, HttpHeaders.CONTENT_TYPE);

    /** {@code UUID.fromString} alone accepts shortened groups such as {@code 1-1-1-1-1}. */
    private static final Pattern UUID_TEXT =
            Pattern.compile("[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}");

    private final IdempotencyStore store;
    private final TransactionTemplate transaction;
    private final JsonMapper json;
    private final IdempotencyProperties properties;
    private final Counter replays;

    IdempotencyAspect(
            IdempotencyStore store,
            PlatformTransactionManager transactionManager,
            JsonMapper json,
            IdempotencyProperties properties,
            MeterRegistry meters) {
        this.store = store;
        // REQUIRED, the default: the use cases the controller calls join this transaction.
        this.transaction = new TransactionTemplate(transactionManager);
        this.json = json;
        this.properties = properties;
        this.replays = Counter.builder("oks.idempotency.replayed")
                .description("Duplicate requests answered with the stored response")
                .register(meters);
    }

    @Around("@annotation(vn.oks.platform.idempotency.Idempotent)")
    @Nullable
    Object once(ProceedingJoinPoint call) throws Throwable {
        MethodSignature signature = (MethodSignature) call.getSignature();
        if (!ResponseEntity.class.isAssignableFrom(signature.getReturnType())) {
            // Checked before anything runs: a wrong use must not get as far as a business write.
            throw new IllegalStateException(
                    "An @Idempotent method must return a ResponseEntity: " + signature.toShortString());
        }
        HttpServletRequest request = currentRequest();
        UUID key = key(request);
        String scope = scope(request);
        String requestHash = Sha256.hex(content(call, request));

        try {
            return transaction.execute(status -> {
                Instant expiresAt = Instant.now().plus(properties.ttl());
                Optional<StoredResponse> stored = store.claimOrReplay(key, scope, requestHash, expiresAt);
                if (stored.isPresent()) {
                    replays.increment();
                    return replay(stored.get());
                }
                ResponseEntity<?> response = proceed(call);
                store.complete(key, scope, toStored(response));
                return response;
            });
        } catch (CheckedFailure e) {
            throw e.failure;
        }
    }

    private static HttpServletRequest currentRequest() {
        return ((ServletRequestAttributes) RequestContextHolder.currentRequestAttributes()).getRequest();
    }

    private static UUID key(HttpServletRequest request) {
        String header = request.getHeader(KEY_HEADER);
        if (header == null || !UUID_TEXT.matcher(header).matches()) {
            throw new DomainException(
                    PlatformErrorCode.IDEMPOTENCY_KEY_MISSING, "The Idempotency-Key header must hold a UUID.");
        }
        return UUID.fromString(header);
    }

    /** Keys of different endpoints and of different callers never meet. */
    private static String scope(HttpServletRequest request) {
        Object pattern = Objects.requireNonNull(request.getAttribute(HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE));
        Principal user = request.getUserPrincipal();
        String caller = user != null ? user.getName() : request.getRemoteAddr();
        return request.getMethod() + " " + pattern + "|" + caller;
    }

    /**
     * What makes two requests the same: the {@code @RequestBody} argument as JSON with sorted members, plus the path
     * variables and request parameters when there are any. The scope only holds the path pattern, so without them a key
     * reused for another resource would replay the response of the first one.
     */
    private byte[] content(ProceedingJoinPoint call, HttpServletRequest request) {
        Object body = requestBody(call);
        Object pathVariables = request.getAttribute(HandlerMapping.URI_TEMPLATE_VARIABLES_ATTRIBUTE);
        boolean noPathVariables = !(pathVariables instanceof Map<?, ?> variables) || variables.isEmpty();
        Map<String, String[]> parameters = request.getParameterMap();
        if (noPathVariables && parameters.isEmpty()) {
            return body == null ? "".getBytes(UTF_8) : canonicalJson(body);
        }
        // Arrays.asList keeps a missing body or path as null, which Map.of would refuse.
        return canonicalJson(Arrays.asList(body, pathVariables, parameters));
    }

    /** The {@code @RequestBody} argument. Refuses a method that takes a body the fingerprint would not see. */
    private static @Nullable Object requestBody(ProceedingJoinPoint call) {
        MethodSignature signature = (MethodSignature) call.getSignature();
        Object body = null;
        // HandlerMethod also finds an annotation that is declared on an interface of the controller.
        for (MethodParameter parameter :
                new HandlerMethod(call.getTarget(), signature.getMethod()).getMethodParameters()) {
            if (HttpEntity.class.isAssignableFrom(parameter.getParameterType())
                    || parameter.hasParameterAnnotation(RequestPart.class)) {
                // RequestEntity is an HttpEntity too.
                throw new IllegalStateException("An @Idempotent method must take its body as @RequestBody, not as an "
                        + "HttpEntity or @RequestPart: " + signature.toShortString());
            }
            if (parameter.hasParameterAnnotation(RequestBody.class)) {
                body = call.getArgs()[parameter.getParameterIndex()];
            }
        }
        return body;
    }

    private byte[] canonicalJson(Object value) {
        return json.writer().with(JsonNodeFeature.WRITE_PROPERTIES_SORTED).writeValueAsBytes(json.valueToTree(value));
    }

    private static ResponseEntity<?> proceed(ProceedingJoinPoint call) {
        Object result;
        try {
            result = call.proceed();
        } catch (RuntimeException | Error e) {
            throw e;
        } catch (Throwable e) {
            throw new CheckedFailure(e);
        }
        if (result instanceof ResponseEntity<?> response) {
            return response;
        }
        throw new IllegalStateException("An @Idempotent method must not return null: "
                + call.getSignature().toShortString());
    }

    private StoredResponse toStored(ResponseEntity<?> response) {
        Object body = response.getBody();
        if (body instanceof CharSequence
                || body instanceof byte[]
                || body instanceof Resource
                || body instanceof StreamingResponseBody) {
            // Written as JSON these would come back as something else than what was sent the first time.
            throw new IllegalStateException("An @Idempotent method answers JSON, it cannot replay a "
                    + body.getClass().getName());
        }
        Map<String, String> headers = new LinkedHashMap<>();
        for (String name : REPLAYED_HEADERS) {
            String value = response.getHeaders().getFirst(name);
            if (value != null) {
                headers.put(name, value);
            }
        }
        return new StoredResponse(
                response.getStatusCode().value(),
                body == null ? "" : json.writeValueAsString(body),
                response.getHeaders().getFirst(HttpHeaders.LOCATION),
                headers);
    }

    private static ResponseEntity<byte[]> replay(StoredResponse stored) {
        ResponseEntity.BodyBuilder response =
                ResponseEntity.status(stored.status()).header(REPLAYED_HEADER, "true");
        String location = stored.location();
        if (location != null) {
            response.header(HttpHeaders.LOCATION, location);
        }
        stored.headers().forEach(response::header);
        if (stored.body().isEmpty()) {
            return response.build();
        }
        if (!stored.headers().containsKey(HttpHeaders.CONTENT_TYPE)) {
            // The first response had none of its own, so it was written as JSON; so is the replay (and the rows that
            // were stored before the headers were kept).
            response.contentType(MediaType.APPLICATION_JSON);
        }
        // Bytes, so no converter writes the stored JSON as a JSON string or changes its charset.
        return response.body(stored.body().getBytes(UTF_8));
    }

    /** Carries a checked exception of the controller through the transaction callback, which cannot throw it. */
    private static final class CheckedFailure extends RuntimeException {

        private final Throwable failure;

        CheckedFailure(Throwable failure) {
            super(failure);
            this.failure = failure;
        }
    }
}
