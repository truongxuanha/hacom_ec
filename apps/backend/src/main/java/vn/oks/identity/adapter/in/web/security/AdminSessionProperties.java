package vn.oks.identity.adapter.in.web.security;

import jakarta.validation.constraints.NotNull;
import java.time.Duration;
import java.time.temporal.ChronoUnit;
import org.hibernate.validator.constraints.time.DurationMin;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.boot.convert.DurationUnit;
import org.springframework.validation.annotation.Validated;

/**
 * The admin session.
 *
 * @param idleTimeout how long a session lives without a request. {@code spring.session.timeout} takes its value from here
 *     (application.yml); this record only makes a useless value stop the application, above all zero or a negative one,
 *     with which a session would never expire
 */
@ConfigurationProperties("oks.identity.session")
@Validated
record AdminSessionProperties(
        @DefaultValue("2h") @DurationUnit(ChronoUnit.SECONDS) @NotNull @DurationMin(minutes = 1)
        Duration idleTimeout) {}
