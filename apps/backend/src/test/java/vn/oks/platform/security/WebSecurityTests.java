package vn.oks.platform.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.head;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.net.URI;
import java.time.Duration;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.security.web.FilterChainProxy;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.session.FindByIndexNameSessionRepository;
import org.springframework.session.Session;
import org.springframework.session.SessionRepository;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import vn.oks.TestcontainersConfiguration;

/**
 * The four security filter chains: admin and auth (session and CSRF), public API (stateless, contributed POSTs),
 * actuator, and everything else (docs, otherwise denied).
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles({"api", "fixtures"})
@Import(TestcontainersConfiguration.class)
class WebSecurityTests {

    private static final String VERSIONED = "/api/v1/admin/_fixtures/versioned/1";
    private static final String PUBLIC = "/api/v1/_fixtures/public-versioned";
    private static final String NEEDS_AUTHORITY = "/api/v1/admin/_fixtures/security/needs-authority";

    @Autowired
    private MockMvc mvc;

    @Autowired
    private ApplicationContext context;

    @Test
    void unauthenticatedAdminRequestReturns401Problem() throws Exception {
        expectProblem(mvc.perform(get(VERSIONED)), 401, "platform.unauthenticated")
                .andExpect(jsonPath("$.instance").value(VERSIONED));
    }

    @Test
    @WithMockUser
    void adminWriteWithoutCsrfIsForbidden() throws Exception {
        expectProblem(mvc.perform(put(VERSIONED).header("If-Match", "\"3\"")), 403, "platform.forbidden");
    }

    @Test
    @WithMockUser
    void authenticatedAdminRequestsPass() throws Exception {
        mvc.perform(get(VERSIONED)).andExpect(status().isOk());
        mvc.perform(put(VERSIONED).with(csrf()).header("If-Match", "\"3\"")).andExpect(status().isOk());
    }

    /** Should the admin chain ever be missing, the public one must not take over its paths. */
    @Test
    void publicChainNeverOpensAdminOrAuthPaths(
            @Autowired WebApplicationContext webContext,
            @Autowired @Qualifier("publicApiSecurity") SecurityFilterChain publicApi)
            throws Exception {
        MockMvc publicChainOnly = MockMvcBuilders.webAppContextSetup(webContext)
                .addFilters(new FilterChainProxy(publicApi))
                .build();

        for (String path : List.of(VERSIONED, "/api/v1/auth/_fixtures/cache/own")) {
            expectProblem(publicChainOnly.perform(get(path)), 403, "platform.forbidden");
        }
        publicChainOnly.perform(get(PUBLIC)).andExpect(status().isOk());
    }

    /** Spring MVC decodes the path before routing, so the matcher of the chain has to do the same. */
    @Test
    void encodedAdminPathIsStillProtected() throws Exception {
        expectProblem(
                mvc.perform(get(URI.create("/api/v1/%61dmin/_fixtures/versioned/1"))), 401, "platform.unauthenticated");
    }

    /** The key of the storefront (rate limit) is for servers: no page may be told that it can send the header. */
    @Test
    void browsersAreNotToldThatTheyMaySendTheInternalKey() throws Exception {
        mvc.perform(request(HttpMethod.OPTIONS, PUBLIC)
                        .header("Origin", "https://elsewhere.example")
                        .header("Access-Control-Request-Method", "GET")
                        .header("Access-Control-Request-Headers", "X-OKS-Internal-Key"))
                .andExpect(status().isForbidden())
                .andExpect(header().doesNotExist("Access-Control-Allow-Origin"))
                .andExpect(header().doesNotExist("Access-Control-Allow-Headers"));
    }

    @Test
    void unauthenticatedAuthRequestReturns401() throws Exception {
        expectProblem(mvc.perform(get("/api/v1/auth/me")), 401, "platform.unauthenticated");
    }

    @Test
    void adminRootWithATrailingSlashNeedsALogin() throws Exception {
        expectProblem(mvc.perform(get("/api/v1/admin/")), 401, "platform.unauthenticated");
    }

    @Test
    @WithMockUser
    void adminRootWithATrailingSlashHoldsNothing() throws Exception {
        expectProblem(mvc.perform(get("/api/v1/admin/")), 404, "platform.not-found");
    }

    /** Only the whole segment is private: {@code adminX} is a public path like any other, with the public rules. */
    @Test
    void pathThatOnlyStartsLikeAdminIsAPublicPath() throws Exception {
        expectProblem(mvc.perform(get("/api/v1/adminX")), 404, "platform.not-found")
                .andExpect(header().doesNotExist("Set-Cookie"));
        expectProblem(mvc.perform(post("/api/v1/adminX")), 403, "platform.forbidden")
                .andExpect(header().doesNotExist("Set-Cookie"));
    }

    /** Open means that the request gets to the controller: here it is refused for what it holds, not for who sends it. */
    @Test
    void csrfTokenAndLoginAreOpen() throws Exception {
        mvc.perform(get("/api/v1/auth/csrf")).andExpect(status().isOk());
        expectProblem(
                mvc.perform(post("/api/v1/auth/login")
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}")),
                400,
                "platform.validation-failed");
    }

    @Test
    void loginWithoutCsrfIsForbidden() throws Exception {
        expectProblem(mvc.perform(post("/api/v1/auth/login")), 403, "platform.forbidden");
    }

    /** Only those two requests are open: the method is part of the rule. */
    @ParameterizedTest
    @CsvSource({
        "GET, /api/v1/auth/login",
        "POST, /api/v1/auth/csrf",
        "POST, /api/v1/auth/logout",
        "POST, /api/v1/auth/password",
        "GET, /api/v1/auth",
        "GET, /api/v1/admin"
    })
    void everythingElseUnderAuthAndAdminNeedsALogin(String method, String path) throws Exception {
        expectProblem(
                mvc.perform(request(HttpMethod.valueOf(method), path).with(csrf())), 401, "platform.unauthenticated");
    }

    @Test
    @WithMockUser
    void methodSecurityDeniesAUserWithoutTheAuthority() throws Exception {
        expectProblem(mvc.perform(get(NEEDS_AUTHORITY)), 403, "platform.forbidden");
    }

    @Test
    @WithMockUser(authorities = "identity:manage")
    void methodSecurityLetsTheAuthorityThrough() throws Exception {
        mvc.perform(get(NEEDS_AUTHORITY)).andExpect(status().isNoContent());
    }

    /** Nothing on the public chain can log in, so a refused request is forbidden, not unauthenticated. */
    @Test
    void unknownPublicPostIsDenied() throws Exception {
        expectProblem(mvc.perform(post("/api/v1/nothing")), 403, "platform.forbidden");
    }

    @Test
    void contributedPublicPostIsPermitted() throws Exception {
        mvc.perform(post("/api/v1/_fixtures/public-submit"))
                .andExpect(status().isNoContent())
                .andExpect(header().doesNotExist("Set-Cookie"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"PUT", "PATCH", "DELETE", "OPTIONS"})
    void publicApiAllowsNoOtherMethod(String method) throws Exception {
        expectProblem(
                mvc.perform(request(HttpMethod.valueOf(method), "/api/v1/_fixtures/public-submit")),
                403,
                "platform.forbidden");
    }

    @Test
    void publicHeadIsPermittedLikeGet() throws Exception {
        mvc.perform(head(PUBLIC))
                .andExpect(status().isOk())
                .andExpect(header().stringValues("Cache-Control", "public, max-age=60"));
    }

    /** Whatever is not the API, the actuator or the docs is refused. */
    @ParameterizedTest
    @CsvSource({
        "GET, /",
        "GET, /anything",
        "GET, /login",
        "POST, /login",
        "POST, /logout",
        "GET, /logout",
        "GET, /api",
        "GET, /api/v2/anything",
        // The actuator is served on the management port only.
        "GET, /actuator/health"
    })
    void everythingElseIsDenied(String method, String path) throws Exception {
        expectProblem(mvc.perform(request(HttpMethod.valueOf(method), path)), 403, "platform.forbidden")
                .andExpect(header().doesNotExist("Set-Cookie"))
                .andExpect(header().doesNotExist("Location"));
    }

    @Test
    void apiDocsAreAvailableOutsideProd() throws Exception {
        mvc.perform(get("/v3/api-docs")).andExpect(status().isOk());
        mvc.perform(get("/swagger-ui/index.html")).andExpect(status().isOk());
    }

    /** The header reaches the firewall only when the controller reads it, which is inside Spring MVC. */
    @Test
    void requestRejectedByTheFirewallInsideAControllerIsABadRequest() throws Exception {
        expectProblem(
                mvc.perform(get(PUBLIC).header("If-None-Match", "\"a\u0001b\"")), 400, "platform.malformed-request");
    }

    @Test
    void indexedSessionRepositoryIsActive() {
        assertThat(context.getBeansOfType(FindByIndexNameSessionRepository.class))
                .hasSize(1);
    }

    @Test
    void sessionsExpireAfterTwoIdleHours() {
        SessionRepository<?> sessions = context.getBean(FindByIndexNameSessionRepository.class);

        Session session = sessions.createSession();

        assertThat(session.getMaxInactiveInterval()).isEqualTo(Duration.ofHours(2));
    }

    private static ResultActions expectProblem(ResultActions result, int status, String code) throws Exception {
        return result.andExpect(status().is(status))
                .andExpect(content().contentType("application/problem+json"))
                .andExpect(header().stringValues("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.type").value("urn:oks:error:" + code))
                .andExpect(jsonPath("$.code").value(code))
                .andExpect(jsonPath("$.status").value(status));
    }
}
