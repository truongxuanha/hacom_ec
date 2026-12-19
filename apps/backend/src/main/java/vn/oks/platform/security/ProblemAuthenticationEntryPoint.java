package vn.oks.platform.security;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.stereotype.Component;
import vn.oks.platform.web.ProblemResponses;
import vn.oks.shared.error.PlatformErrorCode;

/** {@code 401} for a request that needs a login and has none, instead of a redirect or a browser password prompt. */
@Component
class ProblemAuthenticationEntryPoint implements AuthenticationEntryPoint {

    private final ProblemResponses problems;

    ProblemAuthenticationEntryPoint(ProblemResponses problems) {
        this.problems = problems;
    }

    @Override
    public void commence(
            HttpServletRequest request, HttpServletResponse response, AuthenticationException authException)
            throws IOException {
        problems.write(
                response,
                PlatformErrorCode.UNAUTHENTICATED,
                "Sign in to access this resource.",
                request.getRequestURI());
    }
}
