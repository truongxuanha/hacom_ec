package vn.oks.platform.web.http;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.jspecify.annotations.Nullable;
import org.springframework.core.MethodParameter;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.converter.HttpMessageConverter;
import org.springframework.http.server.ServerHttpRequest;
import org.springframework.http.server.ServerHttpResponse;
import org.springframework.http.server.ServletServerHttpRequest;
import org.springframework.http.server.ServletServerHttpResponse;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.ModelAndView;
import org.springframework.web.servlet.mvc.method.annotation.ResponseBodyAdvice;

/**
 * Default {@code Cache-Control} of the public API: a successful {@code GET} or {@code HEAD} may be cached by anyone for a
 * minute, and an error of any method is {@code no-store}, also when a controller returns it as a value
 * ({@code ResponseEntity.status(404)}). A controller that sets its own {@code Cache-Control} keeps it. Admin and auth
 * paths are not registered here: they are always {@code no-store}, which {@link PrivateNoStoreFilter} enforces.
 * <p>
 * The header is only added once the outcome is known, so an error never carries the public value. The interceptor alone
 * cannot do that, because a response with a body is already written when {@code postHandle} runs; hence the
 * {@link ResponseBodyAdvice} half.
 */
@ControllerAdvice
class CacheControlInterceptor implements HandlerInterceptor, ResponseBodyAdvice<Object> {

    private static final String PUBLIC_READ = "public, max-age=60";

    private static final String NO_STORE = "no-store";

    /** Request attribute marking a request to the public API, whose error responses get {@link #NO_STORE}. */
    private static final String PUBLIC_API_ATTRIBUTE = CacheControlInterceptor.class.getName() + ".publicApi";

    /** Request attribute marking a public read, whose successful response gets {@link #PUBLIC_READ}. */
    private static final String PUBLIC_READ_ATTRIBUTE = CacheControlInterceptor.class.getName() + ".publicRead";

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        request.setAttribute(PUBLIC_API_ATTRIBUTE, true);
        if (HttpMethod.GET.matches(request.getMethod()) || HttpMethod.HEAD.matches(request.getMethod())) {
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
        addDefaultCacheControl(request, response);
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
            addDefaultCacheControl(servletRequest.getServletRequest(), servletResponse.getServletResponse());
        }
        return body;
    }

    private static void addDefaultCacheControl(HttpServletRequest request, HttpServletResponse response) {
        if (request.getAttribute(PUBLIC_API_ATTRIBUTE) == null || response.containsHeader(HttpHeaders.CACHE_CONTROL)) {
            return;
        }
        int status = response.getStatus();
        if (status >= HttpStatus.BAD_REQUEST.value()) {
            response.setHeader(HttpHeaders.CACHE_CONTROL, NO_STORE);
            return;
        }
        boolean successful = HttpStatus.Series.resolve(status) == HttpStatus.Series.SUCCESSFUL
                || status == HttpStatus.NOT_MODIFIED.value();
        if (successful && request.getAttribute(PUBLIC_READ_ATTRIBUTE) != null) {
            response.setHeader(HttpHeaders.CACHE_CONTROL, PUBLIC_READ);
        }
    }
}
