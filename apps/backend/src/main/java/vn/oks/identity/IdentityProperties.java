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
import vn.oks.platform.security.Secrets;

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
            @DefaultValue("10") @Min(1) int emailThreshold,

            @DefaultValue("30m") @DurationUnit(ChronoUnit.SECONDS) @NotNull @DurationMin(minutes = 1)
            Duration window) {}

    /**
     * The administrator made when there is no user yet. Without both an address and a password nobody is made. Values that
     * are empty count as not set: deployment tools pass a variable that is not set as an empty one.
     *
     * @param email address to sign in with, without the quotes an env file may put around it
     * @param password its first password, which has to be changed at the first sign-in
     * @param name the name shown, without such quotes; "Administrator" when there is none
     */
    public record Bootstrap(
            @Nullable String email,
            @Nullable String password,
            @DefaultValue("Administrator") String name) {

        private static final String DEFAULT_NAME = "Administrator";

        public Bootstrap {
            email = blankToNull(unquoted(email));
            // Never unquoted: a password may start and end with a quote.
            password = blankToNull(password);
            String shown = unquoted(name);
            name = shown == null || shown.isBlank() ? DEFAULT_NAME : shown;
        }

        /** Without the password: this ends up in logs and diagnostics. */
        @Override
        public String toString() {
            return "Bootstrap[email=" + email + ", password=" + Secrets.masked(password) + ", name=" + name + "]";
        }

        /**
         * Without the surrounding spaces and without one pair of quotes around the value: an env file hands its quotes over
         * as part of it.
         */
        private static @Nullable String unquoted(@Nullable String value) {
            if (value == null) {
                return null;
            }
            String stripped = value.strip();
            boolean quoted = stripped.length() >= 2
                    && (stripped.startsWith("\"") && stripped.endsWith("\"")
                            || stripped.startsWith("'") && stripped.endsWith("'"));
            return quoted ? stripped.substring(1, stripped.length() - 1).strip() : stripped;
        }

        private static @Nullable String blankToNull(@Nullable String value) {
            return value == null || value.isBlank() ? null : value;
        }
    }
}
