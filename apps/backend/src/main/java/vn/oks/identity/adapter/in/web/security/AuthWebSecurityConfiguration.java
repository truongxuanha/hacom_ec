package vn.oks.identity.adapter.in.web.security;

import java.util.List;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication.Type;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpMethod;
import org.springframework.security.authorization.AuthenticatedAuthorizationManager;
import org.springframework.security.authorization.AuthorityAuthorizationManager;
import org.springframework.security.authorization.AuthorizationManager;
import org.springframework.security.authorization.AuthorizationManagers;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.access.AccessDeniedHandler;
import org.springframework.security.web.access.intercept.RequestAuthorizationContext;
import org.springframework.security.web.authentication.session.ChangeSessionIdAuthenticationStrategy;
import org.springframework.security.web.authentication.session.CompositeSessionAuthenticationStrategy;
import org.springframework.security.web.authentication.session.SessionAuthenticationStrategy;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.security.web.context.SecurityContextRepository;
import org.springframework.security.web.csrf.CookieCsrfTokenRepository;
import org.springframework.security.web.csrf.CsrfAuthenticationStrategy;
import org.springframework.security.web.csrf.CsrfTokenRepository;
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
class AuthWebSecurityConfiguration {

    /**
     * Where the CSRF token is kept: a cookie that the script of the app may read, which it sends back in a header. The
     * chain and the sign-in must use the same one, or the sign-in would take back a token the chain does not know.
     */
    @Bean
    CsrfTokenRepository authCsrfTokenRepository() {
        return CookieCsrfTokenRepository.withHttpOnlyFalse();
    }

    /** The sign-in is kept in the session, where the chain looks for it. */
    @Bean
    SecurityContextRepository authSecurityContextRepository() {
        return new HttpSessionSecurityContextRepository();
    }

    /**
     * What a sign-in does to what the visitor held before it: a new session id, and a new CSRF token. Without the first
     * whoever knew the id of the session before the sign-in would be signed in too.
     */
    @Bean
    SessionAuthenticationStrategy authSessionAuthenticationStrategy(CsrfTokenRepository authCsrfTokenRepository) {
        return new CompositeSessionAuthenticationStrategy(List.of(
                new ChangeSessionIdAuthenticationStrategy(), new CsrfAuthenticationStrategy(authCsrfTokenRepository)));
    }

    @Bean
    @Order(1)
    SecurityFilterChain adminSecurity(
            HttpSecurity http,
            CsrfTokenRepository authCsrfTokenRepository,
            SecurityContextRepository authSecurityContextRepository,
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
                        // The admin API is for a user who has chosen their own password. What such a user may still do
                        // is
                        // under /auth: see themselves, change the password, sign out.
                        .requestMatchers("/api/v1/admin/**")
                        .access(signedInWithoutAPasswordChangePending())
                        .anyRequest()
                        .authenticated())
                // The XSRF-TOKEN cookie is readable by the SPA, which sends it back in the X-XSRF-TOKEN header. The
                // repository replaces the one that spa() brings, so that the sign-in can renew the token in it.
                .csrf(csrf -> csrf.spa().csrfTokenRepository(authCsrfTokenRepository))
                .securityContext(context -> context.securityContextRepository(authSecurityContextRepository))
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

    /** Signed in, and not holding {@link PasswordChangeRequiredCodeResolver#AUTHORITY}. */
    private static AuthorizationManager<RequestAuthorizationContext> signedInWithoutAPasswordChangePending() {
        return AuthorizationManagers.allOf(
                AuthenticatedAuthorizationManager.<RequestAuthorizationContext>authenticated(),
                AuthorizationManagers.not(AuthorityAuthorizationManager.<RequestAuthorizationContext>hasAuthority(
                        PasswordChangeRequiredCodeResolver.AUTHORITY)));
    }
}
