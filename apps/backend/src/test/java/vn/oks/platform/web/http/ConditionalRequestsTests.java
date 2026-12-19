package vn.oks.platform.web.http;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.head;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import vn.oks.TestcontainersConfiguration;

/**
 * Optimistic locking with {@code ETag}/{@code If-Match} and the cache headers of the API, through the security filter
 * chain: Spring Security adds its own {@code Cache-Control} to any response that has none.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles({"api", "fixtures"})
@Import(TestcontainersConfiguration.class)
class ConditionalRequestsTests {

    private static final String VERSIONED = "/api/v1/admin/_fixtures/versioned/1";
    private static final String PUBLIC = "/api/v1/_fixtures/public-versioned";
    private static final String PUBLIC_CACHE = "public, max-age=60";

    @Autowired
    private MockMvc mvc;

    @Test
    @WithMockUser
    void getReturnsStrongEtag() throws Exception {
        mvc.perform(get(VERSIONED)).andExpect(status().isOk()).andExpect(header().string("ETag", "\"3\""));
    }

    @Test
    @WithMockUser
    void putWithoutIfMatchReturns428() throws Exception {
        expectProblem(mvc.perform(put(VERSIONED).with(csrf())), 428, "platform.precondition-required");
    }

    @Test
    @WithMockUser
    void putWithWildcardIfMatchReturns428() throws Exception {
        expectProblem(mvc.perform(update("*")), 428, "platform.precondition-required");
    }

    @Test
    @WithMockUser
    void putWithStaleIfMatchReturns412() throws Exception {
        expectProblem(mvc.perform(update("\"2\"")), 412, "platform.precondition-failed");
    }

    @Test
    @WithMockUser
    void putWithCurrentIfMatchReturnsNewEtag() throws Exception {
        mvc.perform(update("\"3\""))
                .andExpect(status().isOk())
                .andExpect(header().string("ETag", "\"4\""))
                .andExpect(jsonPath("$.version").value(4));
    }

    @Test
    @WithMockUser
    void weakIfMatchIsRejected() throws Exception {
        expectProblem(mvc.perform(update("W/\"3\"")), 412, "platform.precondition-failed");
    }

    /** Two header lines are one list; taking only the first would ignore half of the precondition. */
    @Test
    @WithMockUser
    void severalIfMatchValuesAreRejected() throws Exception {
        expectProblem(
                mvc.perform(put(VERSIONED).with(csrf()).header("If-Match", "\"3\"", "\"2\"")),
                412,
                "platform.precondition-failed");
    }

    @Test
    @WithMockUser
    void adminResponsesAreNoStore() throws Exception {
        mvc.perform(get(VERSIONED)).andExpect(header().stringValues("Cache-Control", "no-store"));
        mvc.perform(update("\"3\"")).andExpect(header().stringValues("Cache-Control", "no-store"));
    }

    @Test
    void publicGetHasEtagAndPublicCacheControl() throws Exception {
        mvc.perform(get(PUBLIC))
                .andExpect(status().isOk())
                .andExpect(header().string("ETag", "\"7\""))
                .andExpect(header().stringValues("Cache-Control", PUBLIC_CACHE))
                // Spring Security ran, saw our header and added none of its own caching headers.
                .andExpect(header().string("X-Content-Type-Options", "nosniff"))
                .andExpect(header().doesNotExist("Pragma"))
                .andExpect(header().doesNotExist("Expires"))
                .andExpect(jsonPath("$.version").value(7));
    }

    @Test
    void publicGetWithMatchingIfNoneMatchReturns304() throws Exception {
        mvc.perform(get(PUBLIC).header("If-None-Match", "\"7\""))
                .andExpect(status().isNotModified())
                .andExpect(header().string("ETag", "\"7\""))
                .andExpect(header().stringValues("Cache-Control", PUBLIC_CACHE))
                .andExpect(content().string(""));
    }

    @Test
    void publicGetWithOutdatedIfNoneMatchReturnsTheBody() throws Exception {
        mvc.perform(get(PUBLIC).header("If-None-Match", "\"6\""))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.version").value(7));
    }

    @Test
    void bodilessPublicResponsesAreCacheableToo() throws Exception {
        mvc.perform(get("/api/v1/_fixtures/cache/empty"))
                .andExpect(status().isNoContent())
                .andExpect(header().stringValues("Cache-Control", PUBLIC_CACHE));
    }

    /** Without the security filters: the current chain permits public {@code GET} only. */
    @Test
    void headIsCachedLikeGet(@Autowired WebApplicationContext context) throws Exception {
        MockMvcBuilders.webAppContextSetup(context)
                .build()
                .perform(head(PUBLIC))
                .andExpect(status().isOk())
                .andExpect(header().stringValues("Cache-Control", PUBLIC_CACHE));
    }

    @Test
    @WithMockUser
    void aControllersOwnCacheControlWins() throws Exception {
        mvc.perform(get("/api/v1/_fixtures/cache/own"))
                .andExpect(header().stringValues("Cache-Control", "max-age=300, private"));
        mvc.perform(get("/api/v1/admin/_fixtures/cache/own"))
                .andExpect(header().stringValues("Cache-Control", "max-age=300, private"));
    }

    /** A shared cache must never keep an error, however the error was produced. */
    @ParameterizedTest
    @CsvSource({
        "/api/v1/_fixtures/errors/domain, 409",
        "/api/v1/_fixtures/errors/boom, 500",
        "/api/v1/_fixtures/nope, 404",
        "/api/v1/_fixtures/cache/missing, 404",
        "/api/v1/_fixtures/cache/conflict, 409"
    })
    void publicErrorsAreNeverCached(String path, int status) throws Exception {
        mvc.perform(get(path))
                .andExpect(status().is(status))
                .andExpect(header().string("Cache-Control", containsString("no-store")))
                .andExpect(header().string("Cache-Control", not(containsString("public"))));
    }

    /** The advice hands security exceptions to the filter chain, so no handler of ours sets the header. */
    @Test
    void publicAccessDeniedIsNeverCached() throws Exception {
        mvc.perform(get("/api/v1/_fixtures/errors/denied").with(user("t")))
                .andExpect(status().isForbidden())
                .andExpect(header().string("Cache-Control", containsString("no-store")))
                .andExpect(header().string("Cache-Control", not(containsString("public"))));
    }

    private static MockHttpServletRequestBuilder update(String ifMatch) {
        return put(VERSIONED).with(csrf()).header("If-Match", ifMatch);
    }

    private static ResultActions expectProblem(ResultActions result, int status, String code) throws Exception {
        return result.andExpect(status().is(status))
                .andExpect(content().contentType("application/problem+json"))
                .andExpect(header().stringValues("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.code").value(code));
    }
}
