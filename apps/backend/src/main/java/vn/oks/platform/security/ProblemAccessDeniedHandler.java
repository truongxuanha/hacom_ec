package vn.oks.platform.security;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.List;
import java.util.Optional;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.access.AccessDeniedHandler;
import org.springframework.security.web.csrf.CsrfException;
import org.springframework.stereotype.Component;
import vn.oks.platform.web.ProblemResponses;
import vn.oks.shared.error.ErrorCode;
import vn.oks.shared.error.PlatformErrorCode;
import vn.oks.shared.web.AccessDeniedCodeResolver;

/**
 * {@code 403} for a refused request: missing permission, missing or wrong CSRF token, or a path nobody may call. A module
 * that knows a better word for why a signed-in user was refused provides an {@link AccessDeniedCodeResolver}.
 */
@Component
class ProblemAccessDeniedHandler implements AccessDeniedHandler {

    private final ProblemResponses problems;
    private final ObjectProvider<AccessDeniedCodeResolver> resolvers;

    ProblemAccessDeniedHandler(ProblemResponses problems, ObjectProvider<AccessDeniedCodeResolver> resolvers) {
        this.problems = problems;
        this.resolvers = resolvers;
    }

    @Override
    public void handle(
            HttpServletRequest request, HttpServletResponse response, AccessDeniedException accessDeniedException)
            throws IOException {
        Optional<ErrorCode> reason = reasonFor(accessDeniedException);
        if (reason.isPresent()) {
            problems.write(response, reason.get(), reason.get().title() + ".", request.getRequestURI());
            return;
        }
        problems.write(
                response,
                PlatformErrorCode.FORBIDDEN,
                "You are not allowed to perform this request.",
                request.getRequestURI());
    }

    /**
     * What the user holds says why they were refused only when they were refused for what they hold: a request without a
     * valid CSRF token is refused whoever sends it.
     */
    private Optional<ErrorCode> reasonFor(AccessDeniedException refusal) {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (refusal instanceof CsrfException
                || authentication == null
                || authentication instanceof AnonymousAuthenticationToken) {
            return Optional.empty();
        }
        List<String> authorities = authentication.getAuthorities().stream()
                .map(GrantedAuthority::getAuthority)
                .toList();
        return resolvers
                .orderedStream()
                .map(resolver -> resolver.resolve(authorities))
                .flatMap(Optional::stream)
                .findFirst();
    }
}
