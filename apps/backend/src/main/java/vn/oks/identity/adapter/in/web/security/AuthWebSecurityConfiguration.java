package vn.oks.identity.adapter.in.web.security;

import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication.Type;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.annotation.web.configurers.CsrfConfigurer;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.access.AccessDeniedHandler;
import org.springframework.security.web.savedrequest.NullRequestCache;
import vn.oks.platform.web.http.PrivateApiPaths;

/**
 * The security chain of {@code /api/v1/auth/**} and {@code /api/v1/admin/**}: a session kept in Valkey and CSRF
 * protection for a single-page app. A request needs a login unless it is listed here; what a signed-in user may do is
 * checked by method security ({@code @PreAuthorize}).
 */
@Configuration(proxyBeanMethods = false)
// The migrate role has no web server, and without one there is no HttpSecurity to build a chain from.
@ConditionalOnWebApplication(type = Type.SERVLET)
@EnableMethodSecurity
class AuthWebSecurityConfiguration {

    @Bean
    @Order(1)
    SecurityFilterChain adminSecurity(
            HttpSecurity http,
            AuthenticationEntryPoint problemAuthenticationEntryPoint,
            AccessDeniedHandler problemAccessDeniedHandler)
            throws Exception {
        http.securityMatcher(PrivateApiPaths.PATTERNS.toArray(String[]::new))
                .authorizeHttpRequests(requests -> requests
                        // What a client needs before it has a login.
                        .requestMatchers(HttpMethod.GET, "/api/v1/auth/csrf")
                        .permitAll()
                        .requestMatchers(HttpMethod.POST, "/api/v1/auth/login")
                        .permitAll()
                        .anyRequest()
                        .authenticated())
                // The XSRF-TOKEN cookie is readable by the SPA, which sends it back in the X-XSRF-TOKEN header.
                .csrf(CsrfConfigurer::spa)
                // The SPA has its own login page. Saving the refused request would open a session for any caller.
                .requestCache(cache -> cache.requestCache(new NullRequestCache()))
                .exceptionHandling(exceptions -> exceptions
                        .authenticationEntryPoint(problemAuthenticationEntryPoint)
                        .accessDeniedHandler(problemAccessDeniedHandler))
                .httpBasic(AbstractHttpConfigurer::disable)
                .formLogin(AbstractHttpConfigurer::disable)
                // Logout is an endpoint of this module, not Spring Security's filter with its redirect.
                .logout(AbstractHttpConfigurer::disable);
        return http.build();
    }
}
