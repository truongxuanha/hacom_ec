package vn.oks.platform.security;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.util.List;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.session.web.http.CookieHttpSessionIdResolver;
import org.springframework.session.web.http.CookieSerializer;
import org.springframework.session.web.http.HttpSessionIdResolver;
import org.springframework.session.web.http.SessionRepositoryFilter;
import vn.oks.platform.web.http.PrivateApiPaths;

/**
 * Only the admin and auth paths use the session. Spring Session serves every request, and a browser sends the session
 * cookie of an admin to public paths too; without this, such a public request would load the session from Valkey (Spring
 * MVC and Spring Security both ask for it in passing), extend its life, and fail when Valkey is down.
 * <p>
 * The session filter is changed after its creation instead of declaring an {@link HttpSessionIdResolver} bean: with such a
 * bean, Spring Boot no longer builds the cookie from {@code server.servlet.session.cookie.*}.
 */
@Configuration(proxyBeanMethods = false)
class PrivatePathSessions {

    @Bean
    static BeanPostProcessor privatePathSessionsPostProcessor(ObjectProvider<CookieSerializer> cookieSerializer) {
        return new BeanPostProcessor() {
            @Override
            public Object postProcessAfterInitialization(Object bean, String beanName) {
                if (bean instanceof SessionRepositoryFilter<?> filter) {
                    CookieHttpSessionIdResolver cookie = new CookieHttpSessionIdResolver();
                    cookie.setCookieSerializer(cookieSerializer.getObject());
                    filter.setHttpSessionIdResolver(new PrivatePathsOnly(cookie));
                }
                return bean;
            }
        };
    }

    /** On any other path there is no session id to read, and no cookie is written. */
    private record PrivatePathsOnly(HttpSessionIdResolver delegate) implements HttpSessionIdResolver {

        @Override
        public List<String> resolveSessionIds(HttpServletRequest request) {
            return PrivateApiPaths.matches(request) ? delegate.resolveSessionIds(request) : List.of();
        }

        @Override
        public void setSessionId(HttpServletRequest request, HttpServletResponse response, String sessionId) {
            if (PrivateApiPaths.matches(request)) {
                delegate.setSessionId(request, response, sessionId);
            }
        }

        @Override
        public void expireSession(HttpServletRequest request, HttpServletResponse response) {
            if (PrivateApiPaths.matches(request)) {
                delegate.expireSession(request, response);
            }
        }
    }
}
