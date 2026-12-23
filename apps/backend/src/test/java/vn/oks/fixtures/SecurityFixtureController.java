package vn.oks.fixtures;

import io.swagger.v3.oas.annotations.Hidden;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Endpoints for what the admin chain sets up: method security and the session. */
@Profile("fixtures")
@Hidden
@RestController
public class SecurityFixtureController {

    @GetMapping("/api/v1/admin/_fixtures/security/needs-authority")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @PreAuthorize("hasAuthority('identity:manage')")
    public void needsAuthority() {}

    /** Gives the session a new id, as a login will, so the response has to send the cookie again. */
    @GetMapping("/api/v1/admin/_fixtures/security/rotate-session")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void rotateSession(HttpServletRequest request) {
        request.changeSessionId();
    }
}
