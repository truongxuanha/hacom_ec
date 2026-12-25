package vn.oks.platform.ratelimit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;

import java.io.IOException;
import java.time.Duration;
import java.util.List;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.core.io.ClassPathResource;
import org.springframework.mock.web.MockHttpServletRequest;
import vn.oks.platform.ratelimit.RateLimitGroup.Key;

/** Which group a request falls into, with the groups the application really ships (application.yml). */
class RateLimitGroupMatchingTests {

    private static List<RateLimitGroup> groups = List.of();

    @BeforeAll
    static void bindShippedGroups() throws IOException {
        StandardEnvironment environment = new StandardEnvironment();
        new YamlPropertySourceLoader()
                .load("application", new ClassPathResource("application.yml"))
                .forEach(environment.getPropertySources()::addLast);
        groups = Binder.get(environment)
                .bind("oks.platform.rate-limit", RateLimitProperties.class)
                .get()
                .groups();
    }

    @Test
    void shippedGroupsAreTheAgreedOnesInOrder() {
        assertThat(groups)
                .extracting(
                        RateLimitGroup::name,
                        RateLimitGroup::capacity,
                        RateLimitGroup::period,
                        RateLimitGroup::key,
                        RateLimitGroup::patterns,
                        RateLimitGroup::failOpen)
                .containsExactly(
                        tuple("login", 20, Duration.ofMinutes(15), Key.IP, List.of("POST /api/v1/auth/login"), false),
                        tuple(
                                "password-change",
                                5,
                                Duration.ofMinutes(15),
                                Key.USER,
                                List.of("POST /api/v1/auth/password"),
                                false),
                        tuple(
                                "search-suggest",
                                60,
                                Duration.ofMinutes(1),
                                Key.IP,
                                List.of("GET /api/v1/search/suggest"),
                                true),
                        tuple("public-submit", 5, Duration.ofMinutes(10), Key.IP, List.of(), true),
                        tuple("admin", 600, Duration.ofMinutes(1), Key.USER, List.of("* /api/v1/admin/**"), true),
                        tuple("public-read", 300, Duration.ofMinutes(1), Key.IP, List.of("GET /api/v1/**"), true));
    }

    @ParameterizedTest
    @CsvSource({
        "POST, /api/v1/auth/login, login",
        "POST, /api/v1/auth/password, password-change",
        "POST, /api/v1/auth/%70assword, password-change",
        "GET, /api/v1/search/suggest, search-suggest",
        "GET, /api/v1/admin/x, admin",
        "DELETE, /api/v1/admin/x/1, admin",
        "GET, /api/v1/products, public-read",
        "GET, /api/v1/categories/plc/products, public-read",
        // Spring MVC answers HEAD with the GET handler, so it must count like GET.
        "HEAD, /api/v1/products, public-read",
        "HEAD, /api/v1/search/suggest, search-suggest",
        // Spring MVC decodes the path before routing it: an escaped letter reaches the same handler.
        "POST, /api/v1/auth/%6Cogin, login",
        "GET, /api/v1/%61dmin/x, admin"
    })
    void requestFallsIntoTheFirstMatchingGroup(String method, String path, String group) {
        assertThat(new RateLimitRoutes(groups).groupFor(new MockHttpServletRequest(method, path)))
                .map(RateLimitGroup::name)
                .contains(group);
    }

    @ParameterizedTest
    @CsvSource({"POST, /api/v1/unknown", "OPTIONS, /api/v1/products", "GET, /actuator/health", "GET, /error"})
    void otherRequestsAreNotLimited(String method, String path) {
        assertThat(new RateLimitRoutes(groups).groupFor(new MockHttpServletRequest(method, path)))
                .isEmpty();
    }

    @Test
    void contextPathIsNotPartOfThePattern() {
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/shop/api/v1/auth/login");
        request.setContextPath("/shop");

        assertThat(new RateLimitRoutes(groups).groupFor(request))
                .map(RateLimitGroup::name)
                .contains("login");
    }

    @ParameterizedTest
    @ValueSource(strings = {"/api/v1/x", "GET", "GET /a /b", "get /api/v1/x", ""})
    void malformedPatternStopsTheApplication(String pattern) {
        RateLimitGroup group = new RateLimitGroup("bad", 1, Duration.ofMinutes(1), Key.IP, List.of(pattern), true);

        assertThatThrownBy(() -> new RateLimitRoutes(List.of(group)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("bad");
    }
}
