package vn.oks.fixtures;

import io.swagger.v3.oas.annotations.Hidden;
import org.springframework.context.annotation.Profile;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/** Reads a JSON body of any size, as every endpoint with a {@code @RequestBody} does. */
@Profile("fixtures")
@Hidden
@RestController
public class BodyFixtureController {

    record Body(String text) {}

    @PostMapping("/api/v1/_fixtures/body-length")
    int length(@RequestBody Body body) {
        return body.text().length();
    }
}
