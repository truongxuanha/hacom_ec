package vn.oks.identity.adapter.out.session;

import java.util.function.Supplier;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication.Type;
import org.springframework.dao.DataAccessException;
import org.springframework.session.FindByIndexNameSessionRepository;
import org.springframework.stereotype.Component;
import vn.oks.identity.application.port.out.SessionRevoker;
import vn.oks.identity.domain.UserId;
import vn.oks.shared.error.DomainException;
import vn.oks.shared.error.PlatformErrorCode;

/**
 * Finds the sessions of a user by the name Spring Session indexes them under, which is the name of the sign-in: the user
 * id (see {@code OksPrincipal}).
 */
@Component
// The migrate role has no web server, and so no session store.
@ConditionalOnWebApplication(type = Type.SERVLET)
class SpringSessionRevoker implements SessionRevoker {

    private static final Logger log = LoggerFactory.getLogger(SpringSessionRevoker.class);

    private final Supplier<FindByIndexNameSessionRepository<?>> sessions;

    /**
     * Asked for when it is needed, not when this is made: an application without a session store (a test of the cache,
     * say) has no sessions to end and no one signed in, and starts all the same.
     */
    @Autowired
    SpringSessionRevoker(ObjectProvider<FindByIndexNameSessionRepository<?>> sessions) {
        this(sessions::getObject);
    }

    SpringSessionRevoker(Supplier<FindByIndexNameSessionRepository<?>> sessions) {
        this.sessions = sessions;
    }

    /**
     * @throws DomainException {@link PlatformErrorCode#SERVICE_UNAVAILABLE} when the store cannot be reached: whoever asks
     *     must not go on as if the sessions had ended
     */
    @Override
    public void revokeAllExcept(UserId user, @Nullable String keepSessionId) {
        try {
            FindByIndexNameSessionRepository<?> store = sessions.get();
            for (String id : store.findByPrincipalName(user.value().toString()).keySet()) {
                if (!id.equals(keepSessionId)) {
                    store.deleteById(id);
                }
            }
        } catch (DataAccessException e) {
            log.warn("The sessions of a user cannot be ended: {}", e.toString());
            throw new DomainException(
                    PlatformErrorCode.SERVICE_UNAVAILABLE,
                    "The sessions cannot be ended at the moment. Try again later.");
        }
    }
}
