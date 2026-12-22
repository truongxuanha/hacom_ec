package vn.oks.identity;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import java.time.Duration;
import java.time.temporal.ChronoUnit;
import org.hibernate.validator.constraints.time.DurationMin;
import org.jspecify.annotations.Nullable;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.boot.convert.DurationUnit;
import org.springframework.validation.annotation.Validated;

/**
 * Settings of the identity module ({@code oks.identity.*}). The idle time of a session, {@code oks.identity.session}, is
 * read by the web layer, which owns the session.
 *
 * @param login the counting of failed sign-ins
 * @param bootstrap the first administrator
 */
@ConfigurationProperties("oks.identity")
@Validated
public record IdentityProperties(
        @DefaultValue @Valid Login login, @DefaultValue Bootstrap bootstrap) {

    /**
     * When sign-ins from one place, or for one address, are refused.
     *
     * @param pairThreshold failures of one address from one place after which that place is refused
     * @param emailThreshold failures of one address from anywhere after which every place is refused
     * @param window how long a count lasts, from its first failure
     */
    public record Login(
            @DefaultValue("5") @Min(1) int pairThreshold,
            @DefaultValue("20") @Min(1) int emailThreshold,

            @DefaultValue("15m") @DurationUnit(ChronoUnit.SECONDS) @NotNull @DurationMin(minutes = 1)
            Duration window) {}

    /**
     * The administrator made when there is no user yet. Without both an address and a password nobody is made. Values that
     * are empty count as not set: deployment tools pass a variable that is not set as an empty one.
     *
     * @param email address to sign in with
     * @param password its first password, which has to be changed at the first sign-in
     * @param name the name shown; "Administrator" when there is none
     */
    public record Bootstrap(
            @Nullable String email,
            @Nullable String password,
            @DefaultValue("Administrator") String name) {

        private static final String DEFAULT_NAME = "Administrator";

        public Bootstrap {
            email = blankToNull(email);
            password = blankToNull(password);
            name = name == null || name.isBlank() ? DEFAULT_NAME : name.strip();
        }

        /** Without the password: this ends up in logs and diagnostics. */
        @Override
        public String toString() {
            return "Bootstrap[email=" + email + ", password=" + (password == null ? "not set" : "hidden") + ", name="
                    + name + "]";
        }

        private static @Nullable String blankToNull(@Nullable String value) {
            return value == null || value.isBlank() ? null : value;
        }
    }
}
