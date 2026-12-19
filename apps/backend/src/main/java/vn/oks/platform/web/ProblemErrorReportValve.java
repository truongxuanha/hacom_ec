package vn.oks.platform.web;

import java.io.IOException;
import org.apache.catalina.connector.Request;
import org.apache.catalina.connector.Response;
import org.apache.catalina.valves.ErrorReportValve;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatusCode;
import vn.oks.shared.error.ErrorCode;

/**
 * Tomcat's last resort for an error nobody has answered, in the format of every other error instead of its HTML page. It
 * is reached by requests Tomcat refuses before the application sees them, such as an encoded slash in the path or headers
 * that are too large.
 */
class ProblemErrorReportValve extends ErrorReportValve {

    private static final Logger log = LoggerFactory.getLogger(ProblemErrorReportValve.class);

    private final ProblemResponses problems;

    ProblemErrorReportValve(ProblemResponses problems) {
        this.problems = problems;
    }

    @Override
    protected void report(Request request, Response response, @Nullable Throwable throwable) {
        int status = response.getStatus();
        // The guard of the base class: only an error that has no body yet and that no valve has reported.
        if (status < 400 || response.getContentWritten() > 0 || !response.setErrorReported()) {
            return;
        }
        HttpStatusCode failure = HttpStatusCode.valueOf(status);
        ErrorCode code = ProblemResponses.codeFor(failure);
        String detail = failure.is5xxServerError() ? ProblemResponses.INTERNAL_ERROR_DETAIL : code.title();
        try {
            // No instance: a request refused here need not have a readable path.
            problems.write(response, code, failure, detail, null);
            response.finishResponse();
        } catch (IOException | IllegalStateException e) {
            log.debug("Could not write the error response", e);
        }
    }
}
