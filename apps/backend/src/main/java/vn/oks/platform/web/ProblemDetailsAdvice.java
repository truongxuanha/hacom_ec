package vn.oks.platform.web;

import java.lang.annotation.Annotation;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.BeanInstantiationException;
import org.springframework.beans.TypeMismatchException;
import org.springframework.context.MessageSourceResolvable;
import org.springframework.core.MethodParameter;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.MergedAnnotation;
import org.springframework.core.annotation.Order;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.PessimisticLockingFailureException;
import org.springframework.dao.QueryTimeoutException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.web.firewall.RequestRejectedException;
import org.springframework.validation.FieldError;
import org.springframework.validation.method.ParameterErrors;
import org.springframework.validation.method.ParameterValidationResult;
import org.springframework.web.ErrorResponse;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.ServletWebRequest;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;
import org.springframework.web.servlet.resource.NoResourceFoundException;
import vn.oks.platform.web.RequestBodyLimitFilter.BodyTooLargeException;
import vn.oks.shared.error.DomainException;
import vn.oks.shared.error.ErrorCode;
import vn.oks.shared.error.PlatformErrorCode;
import vn.oks.shared.error.RetryableDomainException;

/**
 * Turns every exception that leaves a controller, or Spring MVC itself, into an RFC 9457 problem response.
 * <p>
 * It catches {@link Exception}, so it has the lowest precedence: an advice that handles a specific exception must
 * declare a higher one with {@link Order}, otherwise this one may win.
 */
@RestControllerAdvice
@Order(Ordered.LOWEST_PRECEDENCE)
class ProblemDetailsAdvice extends ResponseEntityExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(ProblemDetailsAdvice.class);

    private static final Duration RETRY_LOST_WAIT_AFTER = Duration.ofSeconds(1);

    private final ProblemResponses problems;

    ProblemDetailsAdvice(ProblemResponses problems) {
        this.problems = problems;
    }

    /** One entry of the {@code errors} member; {@code field} is empty for a rule about the request as a whole. */
    record InvalidField(String field, String code, String message) {

        static InvalidField of(String field, MessageSourceResolvable error) {
            String[] codes = error.getCodes();
            // The most general code is last: the name of the constraint, such as NotBlank.
            String code = codes == null || codes.length == 0 ? "Invalid" : codes[codes.length - 1];
            // The message of a failed type conversion names Java classes, so it stays out of the response.
            boolean conversionFailed = error instanceof FieldError fieldError && fieldError.isBindingFailure();
            String message = conversionFailed ? null : error.getDefaultMessage();
            return new InvalidField(field, code, message != null ? message : "Invalid value");
        }
    }

    @ExceptionHandler(DomainException.class)
    @Nullable
    ResponseEntity<Object> handleDomainException(DomainException ex, WebRequest request) {
        ErrorCode code = ex.errorCode();
        String detail = Objects.requireNonNullElse(ex.getMessage(), code.title());
        HttpHeaders headers = new HttpHeaders();
        if (ex instanceof RetryableDomainException retryable) {
            headers.set(
                    HttpHeaders.RETRY_AFTER,
                    Long.toString(retryable.retryAfter().toSeconds()));
        }
        return respond(ex, code, HttpStatusCode.valueOf(code.httpStatus()), detail, headers, request);
    }

    /**
     * Spring builds a record parameter, such as {@code PageRequest}, through reflection and wraps what its constructor
     * throws. Without this the catch-all below matches the wrapper before Spring looks at the cause, and bad input from
     * the client becomes a 500.
     */
    @ExceptionHandler(BeanInstantiationException.class)
    @Nullable
    ResponseEntity<Object> handleBeanInstantiation(BeanInstantiationException ex, WebRequest request) {
        return ex.getCause() instanceof DomainException refusal
                ? handleDomainException(refusal, request)
                : handleUnexpected(ex, request);
    }

    /**
     * Method security throws the first two from inside a controller call. Rethrown, they reach the security filter chain,
     * which knows whether the caller is anonymous (401) or lacks the permission (403). The request firewall throws the
     * third when a header or parameter it refuses is first read, and the chain answers that with 400.
     */
    @ExceptionHandler({AccessDeniedException.class, AuthenticationException.class, RequestRejectedException.class})
    void leaveToSecurityFilterChain(RuntimeException ex) {
        throw ex;
    }

    /**
     * The database has ended a statement that waited too long for another transaction, or was part of a deadlock. The request
     * was in order, and nothing is left of its transaction. Logged like any other server error, because a statement that is
     * always too slow ends up here as well.
     */
    @ExceptionHandler({PessimisticLockingFailureException.class, QueryTimeoutException.class})
    @Nullable
    ResponseEntity<Object> handleLostWait(DataAccessException ex, WebRequest request) {
        HttpHeaders headers = new HttpHeaders();
        headers.set(HttpHeaders.RETRY_AFTER, Long.toString(RETRY_LOST_WAIT_AFTER.toSeconds()));
        return respond(
                ex,
                PlatformErrorCode.SERVICE_UNAVAILABLE,
                HttpStatus.SERVICE_UNAVAILABLE,
                "The data is busy with other work at the moment. Send the same request again.",
                headers,
                request);
    }

    @ExceptionHandler(Exception.class)
    @Nullable
    ResponseEntity<Object> handleUnexpected(Exception ex, WebRequest request) {
        return respond(
                ex,
                PlatformErrorCode.INTERNAL_ERROR,
                HttpStatus.INTERNAL_SERVER_ERROR,
                ProblemResponses.INTERNAL_ERROR_DETAIL,
                new HttpHeaders(),
                request);
    }

    @Override
    protected @Nullable ResponseEntity<Object> handleMethodArgumentNotValid(
            MethodArgumentNotValidException ex, HttpHeaders headers, HttpStatusCode status, WebRequest request) {
        List<InvalidField> errors = new ArrayList<>();
        ex.getBindingResult().getFieldErrors().forEach(e -> errors.add(InvalidField.of(e.getField(), e)));
        ex.getBindingResult().getGlobalErrors().forEach(e -> errors.add(InvalidField.of("", e)));
        return validationFailed(ex, errors, headers, status, request);
    }

    /** What Spring raises instead of the above as soon as a controller method has a constraint on a parameter. */
    @Override
    protected @Nullable ResponseEntity<Object> handleHandlerMethodValidationException(
            HandlerMethodValidationException ex, HttpHeaders headers, HttpStatusCode status, WebRequest request) {
        if (status.is5xxServerError()) {
            // A return value failed validation: our bug, not the client's.
            return super.handleHandlerMethodValidationException(ex, headers, status, request);
        }
        List<InvalidField> errors = new ArrayList<>();
        for (ParameterValidationResult result : ex.getParameterValidationResults()) {
            if (result instanceof ParameterErrors bean) {
                // An element of a list body is addressed by its position, such as [1].name.
                Integer index = bean.getContainerIndex();
                String prefix = index == null ? "" : "[" + index + "].";
                bean.getFieldErrors().forEach(e -> errors.add(InvalidField.of(prefix + e.getField(), e)));
                bean.getGlobalErrors().forEach(e -> errors.add(InvalidField.of(prefix, e)));
            } else {
                String name = parameterName(result.getMethodParameter());
                result.getResolvableErrors().forEach(e -> errors.add(InvalidField.of(name, e)));
            }
        }
        ex.getCrossParameterValidationResults().forEach(e -> errors.add(InvalidField.of("", e)));
        return validationFailed(ex, errors, headers, status, request);
    }

    @Override
    protected @Nullable ResponseEntity<Object> handleHttpMessageNotReadable(
            HttpMessageNotReadableException ex, HttpHeaders headers, HttpStatusCode status, WebRequest request) {
        for (Throwable cause = ex.getCause(); cause != null; cause = cause.getCause()) {
            if (cause instanceof BodyTooLargeException tooLarge) {
                return handleDomainException(tooLarge, request);
            }
        }
        // The exception message quotes parser internals and Java types, so it is not passed on.
        String detail = "The request body is missing or cannot be read.";
        return respond(ex, PlatformErrorCode.MALFORMED_REQUEST, status, detail, headers, request);
    }

    /**
     * Spring's own detail quotes the value that could not be converted, which can be a token or personal data, so only
     * the name of the parameter or header is passed on.
     */
    @Override
    protected @Nullable ResponseEntity<Object> handleTypeMismatch(
            TypeMismatchException ex, HttpHeaders headers, HttpStatusCode status, WebRequest request) {
        String detail = ex instanceof MethodArgumentTypeMismatchException mismatch
                ? "The value of '" + mismatch.getName() + "' has the wrong type."
                : "A value of the request has the wrong type.";
        return respond(ex, PlatformErrorCode.MALFORMED_REQUEST, status, detail, headers, request);
    }

    @Override
    protected @Nullable ResponseEntity<Object> handleNoResourceFoundException(
            NoResourceFoundException ex, HttpHeaders headers, HttpStatusCode status, WebRequest request) {
        String detail = "The requested resource does not exist.";
        return respond(ex, PlatformErrorCode.NOT_FOUND, status, detail, headers, request);
    }

    /**
     * Everything the base class handles by itself (405, 415, a missing parameter, a {@code ResponseStatusException},
     * ...) passes through here and gets the same shape as our own errors.
     */
    @Override
    protected @Nullable ResponseEntity<Object> handleExceptionInternal(
            Exception ex, @Nullable Object body, HttpHeaders headers, HttpStatusCode status, WebRequest request) {
        ErrorCode code = ProblemResponses.codeFor(status);
        return respond(ex, code, status, frameworkDetail(ex, body, code, status), headers, request);
    }

    @Override
    protected ResponseEntity<Object> createResponseEntity(
            @Nullable Object body, HttpHeaders headers, HttpStatusCode status, WebRequest request) {
        HttpHeaders problemHeaders = new HttpHeaders();
        // A copy, because the headers of an exception can be read-only.
        problemHeaders.addAll(headers);
        problemHeaders.setCacheControl(ProblemResponses.NO_STORE);
        // Set explicitly, so the client's Accept header cannot change the format of an error.
        problemHeaders.setContentType(MediaType.APPLICATION_PROBLEM_JSON);
        return new ResponseEntity<>(body, problemHeaders, status);
    }

    private @Nullable ResponseEntity<Object> validationFailed(
            Exception ex, List<InvalidField> errors, HttpHeaders headers, HttpStatusCode status, WebRequest request) {
        // The validator reports violations in no particular order.
        errors.sort(Comparator.comparing(InvalidField::field).thenComparing(InvalidField::code));
        ProblemDetail problem = problems.problem(
                PlatformErrorCode.VALIDATION_FAILED, status, "The request is not valid.", path(request));
        problem.setProperty("errors", errors);
        return send(ex, problem, headers, status, request);
    }

    private @Nullable ResponseEntity<Object> respond(
            Exception ex,
            ErrorCode code,
            HttpStatusCode status,
            String detail,
            HttpHeaders headers,
            WebRequest request) {
        return send(ex, problems.problem(code, status, detail, path(request)), headers, status, request);
    }

    /** Every error response leaves through here. */
    private @Nullable ResponseEntity<Object> send(
            Exception ex, ProblemDetail problem, HttpHeaders headers, HttpStatusCode status, WebRequest request) {
        if (status.is5xxServerError()) {
            log.error("Request failed with status {}", status.value(), ex);
        }
        // The superclass method, not our override: it skips a response that is already committed.
        return super.handleExceptionInternal(ex, problem, headers, status, request);
    }

    private static String frameworkDetail(Exception ex, @Nullable Object body, ErrorCode code, HttpStatusCode status) {
        if (status.is5xxServerError()) {
            return ProblemResponses.INTERNAL_ERROR_DETAIL;
        }
        ProblemDetail prepared = body instanceof ProblemDetail problem
                ? problem
                : ex instanceof ErrorResponse response ? response.getBody() : null;
        String detail = prepared == null ? null : prepared.getDetail();
        return detail != null ? detail : code.title();
    }

    /** The name the client used, which a parameter annotation may set differently from the Java name. */
    private static String parameterName(MethodParameter parameter) {
        for (Class<? extends Annotation> type : List.of(RequestParam.class, PathVariable.class, RequestHeader.class)) {
            Annotation annotation = parameter.getParameterAnnotation(type);
            if (annotation != null) {
                // MergedAnnotation resolves the value/name alias.
                String name = MergedAnnotation.from(annotation).getString("name");
                if (!name.isEmpty()) {
                    return name;
                }
            }
        }
        return Objects.requireNonNullElse(parameter.getParameterName(), "");
    }

    /** The path only: a query string can carry personal data or tokens. */
    private static @Nullable String path(WebRequest request) {
        return request instanceof ServletWebRequest servlet
                ? servlet.getRequest().getRequestURI()
                : null;
    }
}
