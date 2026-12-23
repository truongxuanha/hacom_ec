package vn.oks.platform.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.micrometer.tracing.Tracer;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.test.context.runner.WebApplicationContextRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import tools.jackson.databind.json.JsonMapper;
import vn.oks.platform.observability.TraceIds;
import vn.oks.platform.web.ProblemResponses;
import vn.oks.shared.web.AccessDeniedCodeResolver;
import vn.oks.shared.web.PublicEndpointContributor;

/** What a module may open to anonymous {@code POST}: endpoints of its own, never the whole API or the private paths. */
class PublicPostPatternsTests {

    @ParameterizedTest
    @ValueSource(
            strings = {
                "/api/v1/quote-requests",
                "/api/v1/quote-requests/{id}/attachments",
                "/api/v1/quote-requests/**",
                "/api/v1/_fixtures/**",
                // Other first segments than admin and auth, however alike.
                "/api/v1/adminX",
                "/api/v1/auth-help",
                "/api/v1/administrators/applications"
            })
    void acceptsAPatternWithAResourceOfItsOwn(String pattern) {
        assertThat(PublicPostPatterns.collect(Stream.of(opening(pattern)))).containsExactly(pattern);
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                // Outside the public API.
                "quote-requests",
                "/quote-requests",
                "/api/v2/quote-requests",
                "/api/v1",
                "/**",
                "/api/**",
                "",
                // Broader than one resource: each of these would open the endpoints of every module.
                "/api/v1/",
                "/api/v1/**",
                "/api/v1/*",
                "/api/v1/*/submit",
                "/api/v1/{resource}",
                "/api/v1/{*path}",
                "/api/v1/a*",
                "/api/v1/?dmin",
                "/api/v1//admin",
                // The private part of the API.
                "/api/v1/admin",
                "/api/v1/admin/**",
                "/api/v1/admin/users",
                "/api/v1/auth",
                "/api/v1/auth/login"
            })
    void refusesAPatternThatIsOutsideTooBroadOrPrivate(String pattern) {
        assertThatThrownBy(() -> PublicPostPatterns.collect(Stream.of(opening(pattern))))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("'" + pattern + "'");
    }

    @Test
    void collectsThePatternsOfEveryContributor() {
        assertThat(PublicPostPatterns.collect(Stream.of(opening("/api/v1/a"), opening("/api/v1/b", "/api/v1/c"))))
                .containsExactly("/api/v1/a", "/api/v1/b", "/api/v1/c");
    }

    /** The application must not start with such a module, so the check has to be part of building the chain. */
    @Test
    void applicationDoesNotStartWithAContributorThatOpensEverything() {
        runner().withBean(PublicEndpointContributor.class, () -> opening("/api/v1/**"))
                .run(context ->
                        assertThat(context).hasFailed().getFailure().rootCause().hasMessageContaining("'/api/v1/**'"));
    }

    @Test
    void applicationStartsWithAContributorOfItsOwnEndpoints() {
        runner().withBean(PublicEndpointContributor.class, () -> opening("/api/v1/quote-requests"))
                .run(context -> assertThat(context).hasNotFailed());
    }

    @Configuration(proxyBeanMethods = false)
    @EnableWebSecurity
    static class ProblemSupport {

        @Bean
        TraceIds traceIds(ObjectProvider<Tracer> tracer) {
            return new TraceIds(tracer);
        }

        @Bean
        ProblemResponses problemResponses(TraceIds traceIds) {
            return new ProblemResponses(JsonMapper.builder().build(), traceIds);
        }

        @Bean
        ProblemAccessDeniedHandler problemAccessDeniedHandler(
                ProblemResponses problems, ObjectProvider<AccessDeniedCodeResolver> resolvers) {
            return new ProblemAccessDeniedHandler(problems, resolvers);
        }
    }

    private static WebApplicationContextRunner runner() {
        return new WebApplicationContextRunner()
                .withUserConfiguration(ProblemSupport.class, PublicWebSecurityConfiguration.class);
    }

    private static PublicEndpointContributor opening(String... patterns) {
        return () -> List.of(patterns);
    }
}
