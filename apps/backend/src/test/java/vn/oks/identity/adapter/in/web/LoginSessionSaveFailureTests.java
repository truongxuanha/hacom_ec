package vn.oks.identity.adapter.in.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doCallRealMethod;
import static org.mockito.Mockito.doThrow;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static vn.oks.jooq.identity.Tables.USERS;

import com.jayway.jsonpath.JsonPath;
import jakarta.servlet.http.Cookie;
import java.util.UUID;
import org.jooq.DSLContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.session.data.redis.RedisIndexedSessionRepository;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.support.TransactionTemplate;
import vn.oks.TestcontainersConfiguration;
import vn.oks.identity.application.port.out.PasswordHasher;
import vn.oks.identity.application.port.out.UserRepository;
import vn.oks.identity.domain.Email;
import vn.oks.identity.domain.User;
import vn.oks.identity.domain.UserId;

/**
 * The store can pass the guard's check and then fail when the session is written (the response is committed after the
 * controller returned, so the failure surfaces past the controller). The person must get "try again later", not a
 * stack trace and not a cookie for a session that does not exist.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("api")
@Import(TestcontainersConfiguration.class)
class LoginSessionSaveFailureTests {

    private static final String PASSWORD = "correct horse battery";

    @Autowired
    private MockMvc mvc;

    @Autowired
    private UserRepository users;

    @Autowired
    private PasswordHasher hasher;

    @Autowired
    private TransactionTemplate transaction;

    @Autowired
    private DSLContext dsl;

    @MockitoSpyBean
    private RedisIndexedSessionRepository sessionRepository;

    private String address = "";
    private User admin;

    @BeforeEach
    void createTheAdmin() {
        address = "admin-" + UUID.randomUUID() + "@oks.vn";
        admin = User.createBootstrapAdmin(UserId.newId(), Email.of(address), "Site Admin", hasher.hash(PASSWORD));
        transaction.executeWithoutResult(status -> users.insert(admin));
    }

    @AfterEach
    void removeTheAdmin() {
        doCallRealMethod().when(sessionRepository).save(any());
        transaction.executeWithoutResult(status ->
                dsl.deleteFrom(USERS).where(USERS.ID.eq(admin.id().value())).execute());
    }

    @Test
    void aSessionThatCannotBeSavedAnswers503WithoutACookieAndTheNextTryWorks() throws Exception {
        String token = csrfToken();
        doThrow(new RedisConnectionFailureException("the store went away"))
                .when(sessionRepository)
                .save(any());

        MockHttpServletResponse failed = login(token).andReturn().getResponse();

        assertThat(failed.getStatus()).isEqualTo(503);
        assertThat(JsonPath.<String>read(failed.getContentAsString(), "$.code"))
                .isEqualTo("platform.service-unavailable");
        // No cookie for a session that is not there.
        assertThat(failed.getHeaders("Set-Cookie")).noneMatch(cookie -> cookie.startsWith("SESSION="));

        doCallRealMethod().when(sessionRepository).save(any());
        login(token).andExpect(status().isOk());
    }

    private ResultActions login(String token) throws Exception {
        return mvc.perform(post("/api/v1/auth/login")
                .cookie(new Cookie("XSRF-TOKEN", token))
                .header("X-XSRF-TOKEN", token)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"%s\",\"password\":\"%s\"}".formatted(address, PASSWORD)));
    }

    private String csrfToken() throws Exception {
        String body = mvc.perform(get("/api/v1/auth/csrf"))
                .andExpect(status().isOk())
                .andReturn()
                .getResponse()
                .getContentAsString();
        return JsonPath.read(body, "$.token");
    }
}
