package vn.oks.fixtures;

import io.swagger.v3.oas.annotations.Hidden;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Profile;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Writes one log line from inside a request, so a test can check what the structured log of a real request carries
 * (trace and span ids).
 */
@Profile("fixtures")
@Hidden
@RestController
public class LoggingFixtureController {

    private static final Logger log = LoggerFactory.getLogger(LoggingFixtureController.class);

    @GetMapping("/api/v1/_fixtures/log")
    ResponseEntity<Void> log() {
        log.info("fixture-log");
        return ResponseEntity.noContent().build();
    }
}
