package vn.oks.fixtures;

import io.swagger.v3.oas.annotations.Hidden;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** A public form submission, like the request-for-quote form will be; see {@link FixturePublicEndpoints}. */
@Profile("fixtures")
@Hidden
@RestController
public class PublicSubmitFixtureController {

    @PostMapping("/api/v1/_fixtures/public-submit")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void submit() {}
}
