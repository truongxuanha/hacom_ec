package vn.oks.fixtures;

import io.swagger.v3.oas.annotations.Hidden;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import java.util.List;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;
import vn.oks.shared.error.DomainException;
import vn.oks.shared.error.PlatformErrorCode;
import vn.oks.shared.paging.CursorRequest;
import vn.oks.shared.paging.PageRequest;

/**
 * One endpoint per way a request can fail, so tests can check the error response of each. The endpoints that take a body
 * are under the admin path, where the security chain accepts an authenticated POST.
 */
@Profile("fixtures")
@Hidden
@RestController
public class ErrorFixtureController {

    public record Named(@NotBlank String name) {}

    public record Filter(int count) {}

    /** A constructor that fails for a reason that is our bug, not the client's. */
    public record Broken(int value) {
        public Broken {
            if (value < 0) {
                throw new IllegalStateException("secret constructor internals");
            }
        }
    }

    @GetMapping("/api/v1/_fixtures/errors/domain")
    void domain() {
        throw new DomainException(PlatformErrorCode.CONFLICT, "Fixture conflict");
    }

    @GetMapping("/api/v1/_fixtures/errors/boom")
    void boom() {
        throw new IllegalStateException("secret internals");
    }

    /** What method security throws; the security filter chain has to see it. */
    @GetMapping("/api/v1/_fixtures/errors/denied")
    void denied() {
        throw new AccessDeniedException("Fixture access denied");
    }

    @GetMapping("/api/v1/_fixtures/errors/status")
    void status(@RequestParam int code) {
        throw new ResponseStatusException(HttpStatus.valueOf(code), "secret status reason");
    }

    @GetMapping("/api/v1/_fixtures/errors/header")
    void header(@RequestHeader("X-Api-Token") int token) {}

    @PostMapping("/api/v1/admin/_fixtures/errors/validate")
    ResponseEntity<Void> validate(@Valid @RequestBody Named body) {
        return ResponseEntity.noContent().build();
    }

    /** Query parameters bound to an object: a value of the wrong type is a field error, not a type mismatch. */
    @GetMapping("/api/v1/_fixtures/errors/filter")
    void filter(@Valid Filter filter) {}

    /** The shared paging records bound straight from the query string. */
    @GetMapping("/api/v1/_fixtures/errors/page")
    void page(PageRequest request) {}

    @GetMapping("/api/v1/_fixtures/errors/cursor")
    void cursor(CursorRequest request) {}

    @GetMapping("/api/v1/_fixtures/errors/broken")
    void broken(Broken request) {}

    /** Elements of a list body are validated by method validation too. */
    @PostMapping("/api/v1/admin/_fixtures/errors/validate-list")
    ResponseEntity<Void> validateList(@RequestBody List<@Valid Named> body) {
        return ResponseEntity.noContent().build();
    }

    /** A constraint on a parameter switches Spring to method validation, which reports failures differently. */
    @PostMapping("/api/v1/admin/_fixtures/errors/validate-parameters")
    ResponseEntity<Void> validateParameters(
            @RequestParam("page-size") @Min(1) int pageSize, @Valid @RequestBody Named body) {
        return ResponseEntity.noContent().build();
    }
}
