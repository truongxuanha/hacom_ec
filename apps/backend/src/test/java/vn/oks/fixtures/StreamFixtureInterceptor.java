package vn.oks.fixtures;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.jspecify.annotations.Nullable;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;
import org.springframework.web.context.request.NativeWebRequest;
import org.springframework.web.context.request.async.CallableProcessingInterceptor;
import org.springframework.web.context.request.async.WebAsyncUtils;
import org.springframework.web.servlet.AsyncHandlerInterceptor;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/**
 * Lets only one thread at a time touch the response of the streaming fixture: {@code MockHttpServletResponse} keeps its headers
 * in a plain map. When the stream commits the response, Spring Security adds its headers on the streaming thread; the request
 * thread adds the same ones as it leaves the filter chain, and MockMvc then reads them all.
 * <p>
 * The stream has its turn while the request is still inside every filter, as on a server that sends the body at once.
 */
@Profile("fixtures")
@Component
class StreamFixtureInterceptor implements AsyncHandlerInterceptor, WebMvcConfigurer {

    private static final String TURNS = StreamFixtureInterceptor.class.getName();
    private static final int PATIENCE_SECONDS = 10;

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(this).addPathPatterns(VersionedFixtureController.STREAM);
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        if (request.getAttribute(TURNS) == null) {
            Turns turns = new Turns();
            request.setAttribute(TURNS, turns);
            WebAsyncUtils.getAsyncManager(request).registerCallableInterceptor(TURNS, turns);
        }
        return true;
    }

    /** On the request thread, still inside every filter. */
    @Override
    public void afterConcurrentHandlingStarted(HttpServletRequest request, HttpServletResponse response, Object handler)
            throws InterruptedException {
        Turns turns = (Turns) request.getAttribute(TURNS);
        turns.controllerReturned.countDown();
        await(turns.streamed);
    }

    private static void await(CountDownLatch turn) throws InterruptedException {
        if (!turn.await(PATIENCE_SECONDS, TimeUnit.SECONDS)) {
            throw new IllegalStateException("The other thread never finished its turn");
        }
    }

    private static final class Turns implements CallableProcessingInterceptor {

        final CountDownLatch controllerReturned = new CountDownLatch(1);
        final CountDownLatch streamed = new CountDownLatch(1);

        @Override
        public <T> void preProcess(NativeWebRequest request, Callable<T> stream) throws InterruptedException {
            await(controllerReturned);
        }

        @Override
        public <T> void postProcess(NativeWebRequest request, Callable<T> stream, @Nullable Object result) {
            streamed.countDown();
        }
    }
}
