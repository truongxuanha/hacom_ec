package vn.oks.identity.adapter.in.web;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.util.List;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication.Type;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.context.SecurityContextHolderStrategy;
import org.springframework.security.web.authentication.logout.CompositeLogoutHandler;
import org.springframework.security.web.authentication.logout.LogoutHandler;
import org.springframework.security.web.authentication.logout.SecurityContextLogoutHandler;
import org.springframework.security.web.authentication.session.SessionAuthenticationStrategy;
import org.springframework.security.web.context.SecurityContextRepository;
import org.springframework.security.web.csrf.CsrfLogoutHandler;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.security.web.csrf.CsrfTokenRepository;
import org.springframework.stereotype.Component;

/**
 * Starts and ends the session of a user. Spring Security does this itself for a login filter; the sign-in here is a
 * controller (it answers with JSON, and the use case decides who gets in), so what the filter would do is done by hand.
 */
@Component
// The migrate role has no web server, and the beans this works with belong to the security chain of one.
@ConditionalOnWebApplication(type = Type.SERVLET)
class SessionEstablisher {

    private final SessionAuthenticationStrategy onLogin;
    private final SecurityContextRepository contexts;
    private final LogoutHandler onLogout;
    private final SecurityContextHolderStrategy holder = SecurityContextHolder.getContextHolderStrategy();

    SessionEstablisher(
            SessionAuthenticationStrategy onLogin, SecurityContextRepository contexts, CsrfTokenRepository csrfTokens) {
        this.onLogin = onLogin;
        this.contexts = contexts;
        // Ends the session and clears the context, then takes the CSRF token back.
        this.onLogout = new CompositeLogoutHandler(
                List.of(new SecurityContextLogoutHandler(), new CsrfLogoutHandler(csrfTokens)));
    }

    /**
     * Signs the user in: a session id and a CSRF token the visitor held before are replaced (otherwise whoever planted
     * them would hold the session), and the sign-in is kept in the session.
     */
    void establish(Authentication authentication, HttpServletRequest request, HttpServletResponse response) {
        onLogin.onAuthentication(authentication, request, response);
        SecurityContext context = holder.createEmptyContext();
        context.setAuthentication(authentication);
        holder.setContext(context);
        contexts.saveContext(context, request, response);
        // The strategy took the old token back and made a new one ready, which is created only when it is read. Read it
        // here, so that the answer to the sign-in carries it and the app need not ask for another.
        if (request.getAttribute(CsrfToken.class.getName()) instanceof CsrfToken token) {
            token.getToken();
        }
    }

    /** Signs the user out: the session is deleted, and the browser is told to drop the cookies. */
    void end(Authentication authentication, HttpServletRequest request, HttpServletResponse response) {
        onLogout.logout(request, response, authentication);
    }
}
