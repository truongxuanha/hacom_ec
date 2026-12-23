package vn.oks.identity.adapter.out.session;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Import;
import org.springframework.dao.QueryTimeoutException;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.session.FindByIndexNameSessionRepository;
import org.springframework.session.Session;
import org.springframework.test.context.ActiveProfiles;
import vn.oks.TestcontainersConfiguration;
import vn.oks.identity.application.port.out.SessionRevoker;
import vn.oks.identity.domain.UserId;
import vn.oks.shared.error.DomainException;
import vn.oks.shared.error.PlatformErrorCode;

/** Against the real session store: the sessions of a user are found by the index Spring Session keeps. */
@SpringBootTest
@ActiveProfiles("api")
@Import(TestcontainersConfiguration.class)
class SpringSessionRevokerTests {

    @Autowired
    private SessionRevoker revoker;

    @Autowired
    private ApplicationContext context;

    private final UserId user = UserId.newId();
    private final UserId someoneElse = UserId.newId();

    @Test
    void endsEverySessionOfTheUserButTheOneToKeep() {
        String first = sessionOf(user);
        String kept = sessionOf(user);
        String third = sessionOf(user);
        String theirs = sessionOf(someoneElse);

        revoker.revokeAllExcept(user, kept);

        assertThat(exists(first)).isFalse();
        assertThat(exists(third)).isFalse();
        assertThat(exists(kept)).isTrue();
        assertThat(exists(theirs)).isTrue();
        assertThat(sessions().findByPrincipalName(user.value().toString())).containsOnlyKeys(kept);
    }

    @Test
    void withNoSessionToKeepEndsThemAll() {
        String first = sessionOf(user);
        String second = sessionOf(user);
        String theirs = sessionOf(someoneElse);

        revoker.revokeAllExcept(user, null);

        assertThat(exists(first)).isFalse();
        assertThat(exists(second)).isFalse();
        assertThat(exists(theirs)).isTrue();
    }

    @Test
    void aUserWithoutSessionsIsNoError() {
        revoker.revokeAllExcept(user, "no-such-session");

        assertThat(sessions().findByPrincipalName(user.value().toString())).isEmpty();
    }

    @Test
    void aSessionToKeepThatIsNotTheirsEndsAllOfTheirs() {
        String mine = sessionOf(user);
        String theirs = sessionOf(someoneElse);

        revoker.revokeAllExcept(user, theirs);

        assertThat(exists(mine)).isFalse();
        assertThat(exists(theirs)).isTrue();
    }

    /** A session that could not be ended is still alive: that must not look like a success. */
    @Test
    void aStoreThatCannotBeReachedIsAnErrorOfTheService() {
        @SuppressWarnings("unchecked")
        FindByIndexNameSessionRepository<Session> broken = mock(FindByIndexNameSessionRepository.class);
        when(broken.findByPrincipalName(anyString())).thenThrow(new RedisConnectionFailureException("went away"));

        assertThatThrownBy(() -> new SpringSessionRevoker(() -> broken).revokeAllExcept(user, "keep"))
                .isInstanceOfSatisfying(
                        DomainException.class,
                        e -> assertThat(e.errorCode()).isEqualTo(PlatformErrorCode.SERVICE_UNAVAILABLE));
    }

    @Test
    void aSessionThatCannotBeDeletedIsAnErrorOfTheServiceToo() {
        @SuppressWarnings("unchecked")
        FindByIndexNameSessionRepository<Session> broken = mock(FindByIndexNameSessionRepository.class);
        Session other = mock(Session.class);
        doReturn(Map.of("other", other)).when(broken).findByPrincipalName(anyString());
        doThrow(new QueryTimeoutException("timed out")).when(broken).deleteById("other");

        assertThatThrownBy(() -> new SpringSessionRevoker(() -> broken).revokeAllExcept(user, "keep"))
                .isInstanceOfSatisfying(
                        DomainException.class,
                        e -> assertThat(e.errorCode()).isEqualTo(PlatformErrorCode.SERVICE_UNAVAILABLE));
    }

    private String sessionOf(UserId owner) {
        FindByIndexNameSessionRepository<Session> sessions = sessions();
        Session session = sessions.createSession();
        session.setAttribute(
                FindByIndexNameSessionRepository.PRINCIPAL_NAME_INDEX_NAME,
                owner.value().toString());
        sessions.save(session);
        return session.getId();
    }

    private boolean exists(String id) {
        return sessions().findById(id) != null;
    }

    @SuppressWarnings("unchecked")
    private FindByIndexNameSessionRepository<Session> sessions() {
        return context.getBean(FindByIndexNameSessionRepository.class);
    }
}
