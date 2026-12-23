package vn.oks.platform.persistence;

import jakarta.validation.constraints.NotNull;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.validation.annotation.Validated;

/**
 * Which Flyway operation runs when the application starts.
 *
 * @param mode {@link Mode#MIGRATE} applies pending migrations (migrate role, local development);
 *     {@link Mode#VALIDATE} only checks that the schema is up to date (api and worker roles)
 */
@ConfigurationProperties("oks.platform.flyway")
@Validated
public record OksFlywayProperties(
        @DefaultValue("validate") @NotNull Mode mode) {

    public enum Mode {
        MIGRATE,
        VALIDATE
    }
}
