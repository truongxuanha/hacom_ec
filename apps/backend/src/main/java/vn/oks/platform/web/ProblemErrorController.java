package vn.oks.platform.web;

import io.swagger.v3.oas.annotations.Hidden;
import jakarta.servlet.RequestDispatcher;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.springframework.boot.webmvc.error.ErrorController;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.RequestMapping;
import vn.oks.shared.error.ErrorCode;

/**
 * The errors that never reach Spring MVC: a filter calling {@code sendError} or throwing. The servlet container dispatches
 * them to {@code /error}, where Spring Boot's own controller would answer in another format. Nothing about the cause is
 * passed on, only the status: neither the message of {@code sendError} nor the exception is written for clients. The
 * container has already logged an exception.
 */
@Controller
@Hidden
class ProblemErrorController implements ErrorController {

    private final ProblemResponses problems;

    ProblemErrorController(ProblemResponses problems) {
        this.problems = problems;
    }

    @RequestMapping("${spring.web.error.path:${error.path:/error}}")
    void error(HttpServletRequest request, HttpServletResponse response) throws IOException {
        // Without a status this is no error dispatch but a request for this path itself, and there is nothing here.
        HttpStatusCode status = request.getAttribute(RequestDispatcher.ERROR_STATUS_CODE) instanceof Integer value
                ? HttpStatusCode.valueOf(value)
                : HttpStatus.NOT_FOUND;
        ErrorCode code = ProblemResponses.codeFor(status);
        String detail = status.is5xxServerError() ? ProblemResponses.INTERNAL_ERROR_DETAIL : code.title();
        String path = request.getAttribute(RequestDispatcher.ERROR_REQUEST_URI) instanceof String failed
                ? failed
                : request.getRequestURI();
        problems.write(response, code, status, detail, path);
    }
}
