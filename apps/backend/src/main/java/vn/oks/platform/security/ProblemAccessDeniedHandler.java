package vn.oks.platform.security;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.web.access.AccessDeniedHandler;
import org.springframework.stereotype.Component;
import vn.oks.platform.web.ProblemResponses;
import vn.oks.shared.error.PlatformErrorCode;

/** {@code 403} for a refused request: missing permission, missing or wrong CSRF token, or a path nobody may call. */
@Component
class ProblemAccessDeniedHandler implements AccessDeniedHandler {

    private final ProblemResponses problems;

    ProblemAccessDeniedHandler(ProblemResponses problems) {
        this.problems = problems;
    }

    @Override
    public void handle(
            HttpServletRequest request, HttpServletResponse response, AccessDeniedException accessDeniedException)
            throws IOException {
        problems.write(
                response,
                PlatformErrorCode.FORBIDDEN,
                "You are not allowed to perform this request.",
                request.getRequestURI());
    }
}
