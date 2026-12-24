package vn.oks.catalog.adapter.in.web;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.Objects;
import java.util.UUID;
import java.util.function.Consumer;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;
import vn.oks.catalog.domain.Product;

/** An editor at work: reads a product, changes something in what came back, and sends all of it with the ETag. */
final class AdminProductClient {

    static final String PRODUCTS = "/api/v1/admin/products/";

    final UUID userId = UUID.randomUUID();
    private final MockMvc mvc;
    private final JsonMapper json;

    AdminProductClient(MockMvc mvc, JsonMapper json) {
        this.mvc = mvc;
        this.json = json;
    }

    /** What the editor has open. */
    record Form(ObjectNode content, String etag) {}

    ResultActions read(Product product) throws Exception {
        return mvc.perform(get(path(product)).with(signedIn("catalog:read")));
    }

    Form open(Product product) throws Exception {
        MockHttpServletResponse response =
                read(product).andExpect(status().isOk()).andReturn().getResponse();
        return new Form(
                (ObjectNode) json.readTree(response.getContentAsByteArray()),
                Objects.requireNonNull(response.getHeader(HttpHeaders.ETAG)));
    }

    ResultActions edit(Product product, Consumer<ObjectNode> change) throws Exception {
        Form form = open(product);
        change.accept(form.content());
        return save(product, form);
    }

    ResultActions save(Product product, Form form) throws Exception {
        return mvc.perform(request(product, form.content().toString())
                .header(HttpHeaders.IF_MATCH, form.etag())
                .with(signedIn("catalog:write"))
                .with(csrf()));
    }

    static MockHttpServletRequestBuilder request(Product product, String body) {
        return put(path(product)).contentType(MediaType.APPLICATION_JSON).content(body);
    }

    RequestPostProcessor signedIn(String... authorities) {
        return user(userId.toString()).authorities(AuthorityUtils.createAuthorityList(authorities));
    }

    static String path(Product product) {
        return PRODUCTS + product.id().value();
    }
}
