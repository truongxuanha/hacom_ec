package vn.oks.fixtures;

import io.swagger.v3.oas.annotations.Hidden;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Optional;
import org.springframework.context.annotation.Profile;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.core.io.Resource;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestMethod;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.servlet.mvc.method.annotation.StreamingResponseBody;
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
    static final String STREAM = "/api/v1/admin/_fixtures/cache/stream";
    private static final int STREAM_SIZE = 64 * 1024;

    /** What an admin endpoint must never get away with: any shared cache may keep the response. */
    private static final CacheControl SHARED_CACHE =
            CacheControl.maxAge(Duration.ofMinutes(5)).cachePublic();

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

    /** An endpoint with its own cache policy, which only a public path may keep. */
    @GetMapping({"/api/v1/_fixtures/cache/own", "/api/v1/admin/_fixtures/cache/own", "/api/v1/auth/_fixtures/cache/own"
    })
    ResponseEntity<Item> ownCacheControl() {
        return ResponseEntity.ok().cacheControl(SHARED_CACHE).body(new Item("own", 1));
    }

    @GetMapping("/api/v1/admin/_fixtures/cache/no-body")
    ResponseEntity<Void> noBody() {
        return ResponseEntity.noContent().cacheControl(SHARED_CACHE).build();
    }

    @GetMapping("/api/v1/admin/_fixtures/cache/bytes")
    ResponseEntity<byte[]> bytes() {
        return ResponseEntity.ok().cacheControl(SHARED_CACHE).body("file".getBytes(StandardCharsets.UTF_8));
    }

    @GetMapping("/api/v1/admin/_fixtures/cache/resource")
    ResponseEntity<Resource> resource() {
        return ResponseEntity.ok()
                .cacheControl(SHARED_CACHE)
                .body(new ByteArrayResource("file".getBytes(StandardCharsets.UTF_8)));
    }

    /**
     * A streamed body is written on another thread, without passing through any response body advice. It is larger than
     * the server's response buffer, so the headers are sent while it is being written.
     */
    @GetMapping(STREAM)
    ResponseEntity<StreamingResponseBody> stream() {
        return ResponseEntity.ok().cacheControl(SHARED_CACHE).body(out -> out.write(new byte[STREAM_SIZE]));
    }

    /** Writes the servlet response itself and commits it, so nothing can correct the header afterwards. */
    @GetMapping("/api/v1/admin/_fixtures/cache/committed")
    void committed(HttpServletResponse response) throws IOException {
        response.reset();
        response.setHeader(HttpHeaders.CACHE_CONTROL, SHARED_CACHE.getHeaderValue());
        response.addHeader(HttpHeaders.CACHE_CONTROL, "public");
        response.getOutputStream().write("file".getBytes(StandardCharsets.UTF_8));
        response.flushBuffer();
    }

    @GetMapping("/api/v1/_fixtures/cache/empty")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void empty() {}

    /** Error statuses returned as a value, without an exception that the problem advice would see. */
    @GetMapping("/api/v1/_fixtures/cache/missing")
    ResponseEntity<Item> missing() {
        return ResponseEntity.of(Optional.empty());
    }

    @RequestMapping(
            path = "/api/v1/_fixtures/cache/conflict",
            method = {RequestMethod.GET, RequestMethod.POST})
    ResponseEntity<Item> conflict() {
        return ResponseEntity.status(HttpStatus.CONFLICT).body(new Item("conflict", 1));
    }
}
