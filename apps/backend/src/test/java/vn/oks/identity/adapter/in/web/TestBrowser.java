package vn.oks.identity.adapter.in.web;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import jakarta.servlet.http.Cookie;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Map;
import org.jspecify.annotations.Nullable;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/**
 * What a browser keeps between requests: the cookies it was given, sent back as they are. It signs in, and sends the
 * CSRF token the way the single-page app does: asked for first, then sent in a header (the cookie goes along by itself).
 */
class TestBrowser {

    /**
     * Not {@code OKS_SESSION}: without a servlet container the name and the flags of the cookie are not applied to Spring
     * Session's. {@code SessionCookieTests} checks the cookie of a real server.
     */
    static final String SESSION_COOKIE = "SESSION";

    static final String CSRF_COOKIE = "XSRF-TOKEN";
    static final String CSRF_HEADER = "X-XSRF-TOKEN";

    final Map<String, String> cookies = new LinkedHashMap<>();
    private final MockMvc mvc;
    private final String remoteAddress;

    TestBrowser(MockMvc mvc, String remoteAddress) {
        this.mvc = mvc;
        this.remoteAddress = remoteAddress;
    }

    ResultActions read(String path) throws Exception {
        return send(get(path));
    }

    /** Like the app: asks for a token first, then sends it in the header. */
    ResultActions write(String path, @Nullable String json) throws Exception {
        String token = csrfToken();
        MockHttpServletRequestBuilder request = post(path).header(CSRF_HEADER, token);
        if (json != null) {
            request.contentType(MediaType.APPLICATION_JSON).content(json);
        }
        return send(request);
    }

    ResultActions login(String email, String password) throws Exception {
        return write("/api/v1/auth/login", credentials(email, password));
    }

    String csrfToken() throws Exception {
        ResultActions result = read("/api/v1/auth/csrf").andExpect(status().isOk());
        return JsonPath.read(body(result), "$.token");
    }

    @Nullable
    String sessionId() {
        String cookie = cookies.get(SESSION_COOKIE);
        return cookie == null ? null : new String(Base64.getDecoder().decode(cookie), UTF_8);
    }

    ResultActions send(MockHttpServletRequestBuilder request) throws Exception {
        cookies.forEach((name, value) -> request.cookie(new Cookie(name, value)));
        request.with(mock -> {
            mock.setRemoteAddr(remoteAddress);
            return mock;
        });
        ResultActions result = mvc.perform(request);
        for (Cookie cookie : result.andReturn().getResponse().getCookies()) {
            // An empty value or a lifetime of zero is the server taking the cookie back.
            if (cookie.getMaxAge() == 0 || cookie.getValue().isEmpty()) {
                cookies.remove(cookie.getName());
            } else {
                cookies.put(cookie.getName(), cookie.getValue());
            }
        }
        return result;
    }

    static String credentials(String email, String password) {
        return "{\"email\":%s,\"password\":%s}".formatted(quote(email), quote(password));
    }

    static String quote(String text) {
        return "\"" + text.replace("\\", "\\\\").replace("\"", "\\\"") + "\"";
    }

    static String body(ResultActions result) throws Exception {
        return result.andReturn().getResponse().getContentAsString();
    }
}
