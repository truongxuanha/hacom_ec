package vn.oks.identity.adapter.in.web;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import java.time.Duration;
import org.jspecify.annotations.Nullable;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication.Type;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.security.web.csrf.DeferredCsrfToken;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import vn.oks.identity.adapter.in.web.AuthDtos.ChangePasswordRequest;
import vn.oks.identity.adapter.in.web.AuthDtos.CsrfResponse;
import vn.oks.identity.adapter.in.web.AuthDtos.LoginRequest;
import vn.oks.identity.adapter.in.web.AuthDtos.MeResponse;
import vn.oks.identity.application.CurrentUserView;
import vn.oks.identity.application.command.ChangePassword;
import vn.oks.identity.application.command.Login;
import vn.oks.identity.application.command.LoginResult;
import vn.oks.identity.application.command.LoginResult.InvalidCredentials;
import vn.oks.identity.application.command.LoginResult.Success;
import vn.oks.identity.application.command.LoginResult.Throttled;
import vn.oks.identity.application.command.LoginResult.Unavailable;
import vn.oks.identity.application.command.Logout;
import vn.oks.identity.application.query.GetCurrentUser;
import vn.oks.identity.domain.IdentityErrorCode;
import vn.oks.identity.domain.UserId;
import vn.oks.platform.ratelimit.ClientIp;
import vn.oks.shared.error.DomainException;
import vn.oks.shared.error.PlatformErrorCode;
import vn.oks.shared.error.RetryableDomainException;

/**
 * Sign-in, sign-out and password of the admin, and the token a write needs. The first two answers of the sign-in say no more than
 * they must: a wrong password, an unknown address and an account that is switched off are the same refusal.
 */
@RestController
@RequestMapping("/api/v1/auth")
// The migrate role has no web server, and the controller works through the security of one.
@ConditionalOnWebApplication(type = Type.SERVLET)
class AuthController {

    private final Login login;
    private final Logout logout;
    private final ChangePassword changePassword;
    private final GetCurrentUser currentUser;
    private final AuthWebMapper mapper;
    private final SessionEstablisher sessions;

    AuthController(
            Login login,
            Logout logout,
            ChangePassword changePassword,
            GetCurrentUser currentUser,
            AuthWebMapper mapper,
            SessionEstablisher sessions) {
        this.login = login;
        this.logout = logout;
        this.changePassword = changePassword;
        this.currentUser = currentUser;
        this.mapper = mapper;
        this.sessions = sessions;
    }

    /**
     * Gives the token and sends it as the {@code XSRF-TOKEN} cookie: the chain only creates the token when something
     * asks for it, and this is the something. The value is the one of the cookie, which is what the header must hold.
     */
    @GetMapping("/csrf")
    CsrfResponse csrf(HttpServletRequest request) {
        if (!(request.getAttribute(DeferredCsrfToken.class.getName()) instanceof DeferredCsrfToken deferred)) {
            throw new IllegalStateException("The CSRF filter did not run for " + request.getRequestURI());
        }
        CsrfToken token = deferred.get();
        return new CsrfResponse(token.getHeaderName(), token.getToken());
    }

    @PostMapping("/login")
    MeResponse login(@Valid @RequestBody LoginRequest body, HttpServletRequest request, HttpServletResponse response) {
        LoginResult result = login.execute(body.email(), body.password(), ClientIp.of(request));
        return switch (result) {
            case Success success -> signIn(success, request, response);
            case InvalidCredentials ignored ->
                throw new DomainException(IdentityErrorCode.INVALID_CREDENTIALS, "The email or the password is wrong");
            case Throttled throttled ->
                throw new RetryableDomainException(
                        IdentityErrorCode.TOO_MANY_ATTEMPTS,
                        "Too many failed attempts. Try again later",
                        wholeSecondsUp(throttled.retryAfter()));
            case Unavailable ignored ->
                throw new DomainException(
                        IdentityErrorCode.LOGIN_UNAVAILABLE, "Signing in is not possible at the moment");
        };
    }

    @PostMapping("/logout")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void logout(
            @AuthenticationPrincipal @Nullable OksPrincipal principal,
            Authentication authentication,
            HttpServletRequest request,
            HttpServletResponse response) {
        logout.execute(userOf(principal));
        sessions.end(authentication, request, response);
    }

    /**
     * The other sessions of the user end; this one stays, and is signed in again: its ids are new (whoever holds a copy
     * of the cookie is out) and its sign-in no longer holds the pending password change.
     */
    @PostMapping("/password")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void changePassword(
            @Valid @RequestBody ChangePasswordRequest body,
            @AuthenticationPrincipal @Nullable OksPrincipal principal,
            HttpServletRequest request,
            HttpServletResponse response) {
        UserId userId = userOf(principal);
        changePassword.execute(
                userId,
                body.currentPassword(),
                body.newPassword(),
                request.getSession().getId());
        sessions.establish(OksPrincipal.authenticationOf(currentUser.execute(userId)), request, response);
    }

    @GetMapping("/me")
    MeResponse me(@AuthenticationPrincipal @Nullable OksPrincipal principal) {
        return mapper.toResponse(currentUser.execute(userOf(principal)));
    }

    private MeResponse signIn(Success success, HttpServletRequest request, HttpServletResponse response) {
        CurrentUserView user = currentUser.execute(success.userId());
        sessions.establish(OksPrincipal.authenticationOf(user), request, response);
        return mapper.toResponse(user);
    }

    /** A session that holds some other kind of sign-in is not one this module made: it is no sign-in here. */
    private static UserId userOf(@Nullable OksPrincipal principal) {
        if (principal == null) {
            throw new DomainException(PlatformErrorCode.UNAUTHENTICATED, "The session does not belong to a user");
        }
        return new UserId(principal.userId());
    }

    /** {@code Retry-After} counts whole seconds: rounded down, a client would come back too early and be refused again. */
    static Duration wholeSecondsUp(Duration wait) {
        long seconds = wait.getSeconds() + (wait.getNano() > 0 ? 1 : 0);
        return Duration.ofSeconds(Math.max(1, seconds));
    }
}
