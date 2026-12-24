package vn.oks.routing.adapter.in.web;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.net.URI;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.json.JsonCompareMode;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Transactional;
import vn.oks.TestcontainersConfiguration;
import vn.oks.routing.EntityRef;
import vn.oks.routing.EntityType;
import vn.oks.routing.SlugRegistry;

/** The public route endpoint through the security chain, as an anonymous client. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles({"api", "fixtures"})
@Import(TestcontainersConfiguration.class)
// MockMvc handles the request on the thread of the test, so it sees the data and nothing of it stays.
@Transactional
class RouteApiTests {

    private static final String ROUTES = "/api/v1/routes/";

    @Autowired
    private MockMvc mvc;

    @Autowired
    private SlugRegistry registry;

    private final EntityRef pump = new EntityRef(EntityType.PRODUCT, UUID.randomUUID());
    private final String former = "former-" + UUID.randomUUID();
    private final String current = "current-" + UUID.randomUUID();

    @Test
    void theCurrentSlugNamesTheEntity() throws Exception {
        registry.assign(pump, current, true);

        expectRoute(route(current), false);
    }

    @Test
    void aFormerSlugNamesTheCurrentOne() throws Exception {
        registry.assign(pump, former, true);
        registry.assign(pump, current, true);

        expectRoute(route(former), true);
        expectRoute(route(current), false);
    }

    /** Draft: neither the slug nor a former one says that there is something. */
    @Test
    void aHiddenEntityIsAsUnknownAsASlugNobodyHas() throws Exception {
        registry.assign(pump, former, true);
        registry.assign(pump, current, false);

        for (String slug : new String[] {former, current, "unknown-" + UUID.randomUUID()}) {
            expectNotFound(route(slug));
        }
    }

    /** Escaped as a client sends them: capitals, a space, Vietnamese, bytes that are no UTF-8, quotes, 3,000 characters. */
    @ParameterizedTest
    @ValueSource(
            strings = {
                "Passbox",
                "pass%20box",
                "%C4%91i%E1%BB%87n",
                "%FF%FE",
                "-passbox",
                "pass_box.html",
                "'%22",
                "long"
            })
    void textThatCannotBeASlugIsNotFound(String escaped) throws Exception {
        String slug = escaped.equals("long") ? "a".repeat(3000) : escaped;

        expectNotFound(mvc.perform(get(URI.create(ROUTES + slug))));
    }

    @Test
    void theEndpointOnlyReads() throws Exception {
        registry.assign(pump, current, true);

        mvc.perform(post(ROUTES + current)).andExpect(status().isForbidden());
    }

    private ResultActions route(String slug) throws Exception {
        return mvc.perform(get(ROUTES + slug));
    }

    private void expectRoute(ResultActions response, boolean moved) throws Exception {
        response.andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "public, max-age=60"))
                .andExpect(content().json("""
                                {"type": "PRODUCT", "id": "%s", "slug": "%s", "moved": %s}
                                """.formatted(pump.id(), current, moved), JsonCompareMode.STRICT));
    }

    private static void expectNotFound(ResultActions response) throws Exception {
        response.andExpect(status().isNotFound())
                .andExpect(header().string(HttpHeaders.CONTENT_TYPE, "application/problem+json"))
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
                .andExpect(jsonPath("$.code").value("platform.not-found"));
    }
}
