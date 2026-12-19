package vn.oks.platform.web.http;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.asyncDispatch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.head;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.net.URI;
import java.util.List;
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
import org.springframework.test.web.servlet.MvcResult;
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

    /** A second line of defence: the public default is not even registered for private paths. */
    @Test
    void privatePathsNeverGetThePublicDefault(@Autowired WebApplicationContext context) throws Exception {
        MockMvcBuilders.webAppContextSetup(context)
                .build()
                .perform(get(VERSIONED))
                .andExpect(status().isOk())
                .andExpect(header().doesNotExist("Cache-Control"));
    }

    @Test
    void headIsCachedLikeGet() throws Exception {
        mvc.perform(head(PUBLIC))
                .andExpect(status().isOk())
                .andExpect(header().stringValues("Cache-Control", PUBLIC_CACHE));
    }

    @Test
    void aPublicControllersOwnCacheControlWins() throws Exception {
        mvc.perform(get("/api/v1/_fixtures/cache/own"))
                .andExpect(header().stringValues("Cache-Control", "max-age=300, public"));
    }

    /** Spec 7.4: an export or download that asks for caching must still not reach a shared cache. */
    @ParameterizedTest
    @CsvSource({
        "/api/v1/admin/_fixtures/cache/own, 200",
        "/api/v1/auth/_fixtures/cache/own, 200",
        "/api/v1/admin/_fixtures/cache/no-body, 204",
        "/api/v1/admin/_fixtures/cache/bytes, 200",
        "/api/v1/admin/_fixtures/cache/resource, 200",
        "/api/v1/admin/_fixtures/cache/committed, 200",
        // An encoded path reaches the same controller.
        "/api/v1/%61dmin/_fixtures/cache/own, 200"
    })
    @WithMockUser
    void adminAndAuthResponsesAreNoStoreWhateverTheControllerSets(String path, int status) throws Exception {
        mvc.perform(get(URI.create(path)))
                .andExpect(status().is(status))
                .andExpect(header().stringValues("Cache-Control", "no-store"));
    }

    @Test
    @WithMockUser
    void streamedAdminResponsesAreNoStore() throws Exception {
        MvcResult started = mvc.perform(get("/api/v1/admin/_fixtures/cache/stream"))
                .andExpect(request().asyncStarted())
                // What the streaming thread sends: a real server ignores any change once the body is under way.
                .andExpect(header().stringValues("Cache-Control", "no-store"))
                .andReturn();

        mvc.perform(asyncDispatch(started))
                .andExpect(status().isOk())
                .andExpect(header().stringValues("Cache-Control", "no-store"));
    }

    /** Refused by the security chain before any controller: still nothing but no-store. */
    @Test
    void refusedAdminRequestsAreNoStore() throws Exception {
        mvc.perform(get(VERSIONED))
                .andExpect(status().isUnauthorized())
                .andExpect(header().stringValues("Cache-Control", "no-store"));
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
                .andExpect(header().stringValues("Cache-Control", "no-store"));
    }

    /**
     * An error returned as a value gets the header from us, not only from Spring Security, whose default is left out
     * here. A {@code POST} is covered too.
     */
    @Test
    void errorsReturnedAsValuesAreNoStoreWithoutSpringSecurity(@Autowired WebApplicationContext context)
            throws Exception {
        MockMvc withoutSecurity = MockMvcBuilders.webAppContextSetup(context).build();

        for (MockHttpServletRequestBuilder request : List.of(
                get("/api/v1/_fixtures/cache/missing"),
                get("/api/v1/_fixtures/cache/conflict"),
                post("/api/v1/_fixtures/cache/conflict"))) {
            withoutSecurity
                    .perform(request)
                    .andExpect(status().is4xxClientError())
                    .andExpect(header().stringValues("Cache-Control", "no-store"));
        }
    }

    /** The default is for errors only: a successful POST is not a public read. */
    @Test
    void successfulPublicPostGetsNoDefaultOfOurs(@Autowired WebApplicationContext context) throws Exception {
        MockMvcBuilders.webAppContextSetup(context)
                .build()
                .perform(post("/api/v1/_fixtures/public-submit"))
                .andExpect(status().isNoContent())
                .andExpect(header().doesNotExist("Cache-Control"));
    }

    /** The advice hands security exceptions to the filter chain, so no handler of ours sets the header. */
    @Test
    void publicAccessDeniedIsNeverCached() throws Exception {
        mvc.perform(get("/api/v1/_fixtures/errors/denied").with(user("t")))
                .andExpect(status().isForbidden())
                .andExpect(header().stringValues("Cache-Control", "no-store"));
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
