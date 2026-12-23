package vn.oks.platform.security;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication.Type;
import org.springframework.boot.security.autoconfigure.actuate.web.servlet.EndpointRequest;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpMethod;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.access.AccessDeniedHandler;
import org.springframework.security.web.firewall.RequestRejectedHandler;
import org.springframework.security.web.savedrequest.NullRequestCache;
import vn.oks.platform.web.ProblemResponses;
import vn.oks.platform.web.http.PrivateApiPaths;
import vn.oks.shared.error.PlatformErrorCode;
import vn.oks.shared.web.PublicEndpointContributor;

/**
 * The security chains of everything that is not admin or auth (the identity module's chain, {@code @Order(1)}, takes
 * those first). None of them uses a session, and the last one matches every remaining request, so nothing is served
 * without a rule that allows it.
 */
@Configuration(proxyBeanMethods = false)
// The migrate role has no web server, and without one there is no HttpSecurity to build a chain from.
@ConditionalOnWebApplication(type = Type.SERVLET)
class PublicWebSecurityConfiguration {

    private static final Logger log = LoggerFactory.getLogger(PublicWebSecurityConfiguration.class);

    private static final String PUBLIC_API = "/api/v1/**";

    /**
     * The public API: anyone may read, and {@code POST} where a module asks for it. No cookie authenticates these
     * requests, so there is nothing for CSRF to abuse.
     */
    @Bean
    @Order(2)
    SecurityFilterChain publicApiSecurity(
            HttpSecurity http,
            ObjectProvider<PublicEndpointContributor> contributors,
            AccessDeniedHandler problemAccessDeniedHandler)
            throws Exception {
        String[] publicPosts =
                PublicPostPatterns.collect(contributors.orderedStream()).toArray(String[]::new);
        http.securityMatcher(PUBLIC_API)
                .authorizeHttpRequests(requests -> {
                    // The admin chain takes these first. Refused here too, so that none of the public rules could open
                    // them
                    // if that chain were ever missing.
                    requests.requestMatchers(PrivateApiPaths.PATTERNS.toArray(String[]::new))
                            .denyAll();
                    requests.requestMatchers(HttpMethod.GET, PUBLIC_API).permitAll();
                    requests.requestMatchers(HttpMethod.HEAD, PUBLIC_API).permitAll();
                    if (publicPosts.length > 0) {
                        requests.requestMatchers(HttpMethod.POST, publicPosts).permitAll();
                    }
                    requests.anyRequest().denyAll();
                })
                .csrf(AbstractHttpConfigurer::disable);
        withoutLogin(http, problemAccessDeniedHandler);
        return http.build();
    }

    /**
     * The actuator, which has a port of its own that Nginx never exposes. The matcher only matches on that port: on the
     * public port these paths fall through to the last chain and are refused.
     */
    @Bean
    @Order(3)
    SecurityFilterChain actuatorSecurity(HttpSecurity http) throws Exception {
        http.securityMatcher(EndpointRequest.toAnyEndpoint())
                .authorizeHttpRequests(requests -> requests.anyRequest().permitAll())
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .logout(AbstractHttpConfigurer::disable);
        return http.build();
    }

    /** API docs and the error dispatch; every other request that reaches this chain is refused. */
    @Bean
    @Order(4)
    SecurityFilterChain docsAndFallbackSecurity(HttpSecurity http, AccessDeniedHandler problemAccessDeniedHandler)
            throws Exception {
        http.authorizeHttpRequests(requests -> requests
                        // Switched off in the prod profile; see application-prod.yml.
                        .requestMatchers("/v3/api-docs/**", "/swagger-ui/**", "/swagger-ui.html")
                        .permitAll()
                        // Where the servlet container sends errors; see ProblemErrorController.
                        .requestMatchers("/error")
                        .permitAll()
                        .anyRequest()
                        .denyAll())
                .csrf(AbstractHttpConfigurer::disable);
        withoutLogin(http, problemAccessDeniedHandler);
        return http.build();
    }

    /**
     * A request refused by the request firewall (a suspicious URL, method, header or parameter). Spring Security would
     * leave it to the container; this answers in the format of every other error. The rejected URL is not repeated.
     */
    @Bean
    RequestRejectedHandler problemRequestRejectedHandler(ProblemResponses problems) {
        return (request, response, rejection) -> {
            log.debug("Request refused by the firewall", rejection);
            if (!response.isCommitted()) {
                problems.write(response, PlatformErrorCode.MALFORMED_REQUEST, "The request was rejected.", null);
            }
        };
    }

    /**
     * No session, nothing saved for after a login and no logout. Nobody can log in here, so an anonymous request that is
     * not allowed is forbidden ({@code 403}), not unauthenticated.
     */
    private static void withoutLogin(HttpSecurity http, AccessDeniedHandler refused) throws Exception {
        http.sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .requestCache(cache -> cache.requestCache(new NullRequestCache()))
                .logout(AbstractHttpConfigurer::disable)
                .exceptionHandling(exceptions -> exceptions
                        .authenticationEntryPoint((request, response, failure) -> refused.handle(
                                request, response, new AccessDeniedException("Login is not possible here", failure)))
                        .accessDeniedHandler(refused));
    }
}
