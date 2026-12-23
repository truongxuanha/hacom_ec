package vn.oks.platform.security;

import static org.assertj.core.api.Assertions.assertThat;

import io.micrometer.tracing.Tracer;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.support.DefaultListableBeanFactory;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.csrf.DefaultCsrfToken;
import org.springframework.security.web.csrf.InvalidCsrfTokenException;
import org.springframework.security.web.csrf.MissingCsrfTokenException;
import tools.jackson.databind.json.JsonMapper;
import vn.oks.platform.observability.TraceIds;
import vn.oks.platform.web.ProblemResponses;
import vn.oks.shared.error.ErrorCode;
import vn.oks.shared.web.AccessDeniedCodeResolver;

/** A refusal is {@code forbidden}, unless a module knows a better word for why this user was refused. */
class ProblemAccessDeniedHandlerTests {

    private enum TestCode implements ErrorCode {
        CHANGE_FIRST;

        @Override
        public String code() {
            return "test.change-first";
        }

        @Override
        public int httpStatus() {
            return 403;
        }

        @Override
        public String title() {
            return "Change first";
        }
    }

    private final ProblemResponses problems = new ProblemResponses(
            JsonMapper.builder().build(), new TraceIds(new DefaultListableBeanFactory().getBeanProvider(Tracer.class)));
    private final List<Collection<String>> asked = new ArrayList<>();

    @AfterEach
    void clearTheContext() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void withoutAResolverTheAnswerIsForbidden() throws Exception {
        signIn("catalog:read");

        MockHttpServletResponse response = refuse(handler(), new AccessDeniedException("no"));

        assertThat(response.getStatus()).isEqualTo(403);
        assertThat(response.getContentAsString()).contains("\"code\":\"platform.forbidden\"");
    }

    @Test
    void aResolverThatKnowsTheReasonNamesIt() throws Exception {
        signIn("catalog:read", "PENDING");

        MockHttpServletResponse response = refuse(handler(known("PENDING")), new AccessDeniedException("no"));

        assertThat(response.getStatus()).isEqualTo(403);
        assertThat(response.getContentAsString()).contains("\"code\":\"test.change-first\"");
        // The words are the ones of the code, not the plain refusal.
        assertThat(response.getContentAsString()).contains("\"title\":\"Change first\"");
        assertThat(response.getContentAsString()).contains("\"detail\":\"Change first.\"");
        assertThat(response.getContentAsString()).contains("\"instance\":\"/api/v1/admin/x\"");
        assertThat(asked).hasSize(1);
        assertThat(asked.getFirst()).containsExactlyInAnyOrder("catalog:read", "PENDING");
    }

    @Test
    void aResolverThatDoesNotKnowLeavesTheAnswerAsItIs() throws Exception {
        signIn("catalog:read");

        MockHttpServletResponse response = refuse(handler(known("PENDING")), new AccessDeniedException("no"));

        assertThat(response.getContentAsString()).contains("\"code\":\"platform.forbidden\"");
    }

    @Test
    void theFirstResolverThatKnowsDecides() throws Exception {
        signIn("PENDING");
        AccessDeniedCodeResolver silent = authorities -> Optional.empty();

        MockHttpServletResponse response = refuse(handler(silent, known("PENDING")), new AccessDeniedException("no"));

        assertThat(response.getContentAsString()).contains("\"code\":\"test.change-first\"");
    }

    /** A request without a valid token is not refused for what the user holds: the answer must not say it is. */
    @Test
    void aMissingOrWrongCsrfTokenIsForbiddenWhateverTheUserHolds() throws Exception {
        signIn("PENDING");

        for (AccessDeniedException refusal : List.of(
                new MissingCsrfTokenException("none"),
                new InvalidCsrfTokenException(new DefaultCsrfToken("X-XSRF-TOKEN", "_csrf", "expected"), "wrong"))) {
            MockHttpServletResponse response = refuse(handler(known("PENDING")), refusal);

            assertThat(response.getContentAsString()).contains("\"code\":\"platform.forbidden\"");
        }
        assertThat(asked).isEmpty();
    }

    @Test
    void withNoOneSignedInNobodyIsAsked() throws Exception {
        MockHttpServletResponse response = refuse(handler(known("PENDING")), new AccessDeniedException("no"));

        assertThat(response.getContentAsString()).contains("\"code\":\"platform.forbidden\"");
        assertThat(asked).isEmpty();
    }

    /** A visitor who is not signed in holds what the anonymous filter gives, which says nothing about a user. */
    @Test
    void anAnonymousVisitorIsNoUserToAskAbout() throws Exception {
        SecurityContextHolder.getContext()
                .setAuthentication(new AnonymousAuthenticationToken(
                        "key", "anonymous", AuthorityUtils.createAuthorityList("PENDING")));

        MockHttpServletResponse response = refuse(handler(known("PENDING")), new AccessDeniedException("no"));

        assertThat(response.getContentAsString()).contains("\"code\":\"platform.forbidden\"");
        assertThat(asked).isEmpty();
    }

    private AccessDeniedCodeResolver known(String authority) {
        return authorities -> {
            asked.add(List.copyOf(authorities));
            return authorities.contains(authority) ? Optional.of(TestCode.CHANGE_FIRST) : Optional.empty();
        };
    }

    private ProblemAccessDeniedHandler handler(AccessDeniedCodeResolver... resolvers) {
        DefaultListableBeanFactory beans = new DefaultListableBeanFactory();
        for (int i = 0; i < resolvers.length; i++) {
            beans.registerSingleton("resolver" + i, resolvers[i]);
        }
        return new ProblemAccessDeniedHandler(problems, beans.getBeanProvider(AccessDeniedCodeResolver.class));
    }

    private static void signIn(String... authorities) {
        SecurityContextHolder.getContext()
                .setAuthentication(UsernamePasswordAuthenticationToken.authenticated(
                        "someone", null, AuthorityUtils.createAuthorityList(authorities)));
    }

    private static MockHttpServletResponse refuse(ProblemAccessDeniedHandler handler, AccessDeniedException refusal)
            throws Exception {
        MockHttpServletResponse response = new MockHttpServletResponse();
        handler.handle(new MockHttpServletRequest("GET", "/api/v1/admin/x"), response, refusal);
        return response;
    }
}
