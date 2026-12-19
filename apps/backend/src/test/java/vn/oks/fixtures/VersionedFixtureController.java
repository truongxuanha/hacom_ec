package vn.oks.fixtures;

import io.swagger.v3.oas.annotations.Hidden;
import java.time.Duration;
import java.util.Optional;
import org.springframework.context.annotation.Profile;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.context.request.WebRequest;
import vn.oks.platform.web.http.ETags;
import vn.oks.platform.web.http.IfMatch;
import vn.oks.shared.error.DomainException;
import vn.oks.shared.error.PlatformErrorCode;

/**
 * Resources with a version, for the tests of conditional requests and cache headers. Nothing is stored: the admin
 * resource is always at version 3 and the public one at version 7.
 */
@Profile("fixtures")
@Hidden
@RestController
public class VersionedFixtureController {

    private static final long ADMIN_VERSION = 3;
    private static final long PUBLIC_VERSION = 7;

    public record Item(String id, long version) {}

    @GetMapping("/api/v1/admin/_fixtures/versioned/{id}")
    ResponseEntity<Item> get(@PathVariable String id) {
        return ETags.versioned(new Item(id, ADMIN_VERSION), ADMIN_VERSION);
    }

    @PutMapping("/api/v1/admin/_fixtures/versioned/{id}")
    ResponseEntity<Item> update(@PathVariable String id, IfMatch ifMatch) {
        if (ifMatch.version() != ADMIN_VERSION) {
            throw new DomainException(PlatformErrorCode.PRECONDITION_FAILED, "The fixture has changed.");
        }
        return ETags.versioned(new Item(id, ADMIN_VERSION + 1), ADMIN_VERSION + 1);
    }

    @GetMapping("/api/v1/_fixtures/public-versioned")
    ResponseEntity<Item> publicRead(WebRequest request) {
        return ETags.conditional(request, ETags.of(PUBLIC_VERSION), () -> new Item("public", PUBLIC_VERSION));
    }

    /** An endpoint with its own cache policy. */
    @GetMapping({"/api/v1/_fixtures/cache/own", "/api/v1/admin/_fixtures/cache/own"})
    ResponseEntity<Item> ownCacheControl() {
        return ResponseEntity.ok()
                .cacheControl(CacheControl.maxAge(Duration.ofMinutes(5)).cachePrivate())
                .body(new Item("own", 1));
    }

    @GetMapping("/api/v1/_fixtures/cache/empty")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void empty() {}

    /** Error statuses returned as a value, without an exception that the problem advice would see. */
    @GetMapping("/api/v1/_fixtures/cache/missing")
    ResponseEntity<Item> missing() {
        return ResponseEntity.of(Optional.empty());
    }

    @GetMapping("/api/v1/_fixtures/cache/conflict")
    ResponseEntity<Item> conflict() {
        return ResponseEntity.status(HttpStatus.CONFLICT).body(new Item("conflict", 1));
    }
}
