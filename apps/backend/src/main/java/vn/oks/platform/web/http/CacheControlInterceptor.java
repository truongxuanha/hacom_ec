package vn.oks.platform.web.http;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.util.List;
import java.util.stream.Stream;
import org.jspecify.annotations.Nullable;
import org.springframework.core.MethodParameter;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.converter.HttpMessageConverter;
import org.springframework.http.server.PathContainer;
import org.springframework.http.server.ServerHttpRequest;
import org.springframework.http.server.ServerHttpResponse;
import org.springframework.http.server.ServletServerHttpRequest;
import org.springframework.http.server.ServletServerHttpResponse;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.ModelAndView;
import org.springframework.web.servlet.mvc.method.annotation.ResponseBodyAdvice;
import org.springframework.web.util.ServletRequestPathUtils;
import org.springframework.web.util.pattern.PathPattern;
import org.springframework.web.util.pattern.PathPatternParser;

/**
 * Default {@code Cache-Control} of the API. Admin and auth responses are never stored. A successful {@code GET} or
 * {@code HEAD} elsewhere may be cached by anyone for a minute. A controller that sets its own {@code Cache-Control} keeps
 * it.
 * <p>
 * The public value is only added once the outcome is known, so an error never carries it: without a header of ours,
 * Spring Security answers with {@code no-store}. The interceptor alone cannot do that, because a response with a body is
 * already written when {@code postHandle} runs; hence the {@link ResponseBodyAdvice} half.
 */
@ControllerAdvice
class CacheControlInterceptor implements HandlerInterceptor, ResponseBodyAdvice<Object> {

    private static final String NO_STORE = "no-store";

    private static final String PUBLIC_READ = "public, max-age=60";

    /** Request attribute marking a request whose successful response gets {@link #PUBLIC_READ}. */
    private static final String PUBLIC_READ_ATTRIBUTE = CacheControlInterceptor.class.getName() + ".publicRead";

    private static final List<PathPattern> PRIVATE_PATHS = Stream.of("/api/v1/admin/**", "/api/v1/auth/**")
            .map(PathPatternParser.defaultInstance::parse)
            .toList();

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        // Matched the way Spring MVC matches routes, so a path cannot reach an admin controller and pass for public.
        PathContainer path =
                ServletRequestPathUtils.getParsedRequestPath(request).pathWithinApplication();
        if (PRIVATE_PATHS.stream().anyMatch(pattern -> pattern.matches(path))) {
            // Set before the controller runs, so errors have it too; a controller's own header replaces it.
            response.setHeader(HttpHeaders.CACHE_CONTROL, NO_STORE);
        } else if (HttpMethod.GET.matches(request.getMethod()) || HttpMethod.HEAD.matches(request.getMethod())) {
            request.setAttribute(PUBLIC_READ_ATTRIBUTE, true);
        }
        return true;
    }

    /** Covers responses without a body (204, 304), which are not committed yet. */
    @Override
    public void postHandle(
            HttpServletRequest request,
            HttpServletResponse response,
            Object handler,
            @Nullable ModelAndView modelAndView) {
        allowPublicCaching(request, response);
    }

    @Override
    public boolean supports(MethodParameter returnType, Class<? extends HttpMessageConverter<?>> converterType) {
        return true;
    }

    /** Covers responses with a body: the status is set and nothing is written yet. */
    @Override
    public @Nullable Object beforeBodyWrite(
            @Nullable Object body,
            MethodParameter returnType,
            MediaType selectedContentType,
            Class<? extends HttpMessageConverter<?>> selectedConverterType,
            ServerHttpRequest request,
            ServerHttpResponse response) {
        if (request instanceof ServletServerHttpRequest servletRequest
                && response instanceof ServletServerHttpResponse servletResponse) {
            allowPublicCaching(servletRequest.getServletRequest(), servletResponse.getServletResponse());
        }
        return body;
    }

    private static void allowPublicCaching(HttpServletRequest request, HttpServletResponse response) {
        int status = response.getStatus();
        boolean successful = HttpStatus.Series.resolve(status) == HttpStatus.Series.SUCCESSFUL
                || status == HttpStatus.NOT_MODIFIED.value();
        if (successful
                && request.getAttribute(PUBLIC_READ_ATTRIBUTE) != null
                && !response.containsHeader(HttpHeaders.CACHE_CONTROL)) {
            response.setHeader(HttpHeaders.CACHE_CONTROL, PUBLIC_READ);
        }
    }
}
