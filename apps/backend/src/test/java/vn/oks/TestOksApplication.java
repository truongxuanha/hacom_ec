package vn.oks;

import java.util.Arrays;
import java.util.stream.Stream;
import org.jspecify.annotations.Nullable;
import org.springframework.boot.SpringApplication;

/**
 * Runs the application against throwaway PostgreSQL and Valkey containers, without docker-compose.
 * <p>
 * The {@code local} profile is not activated: its settings point at the compose services, so the
 * {@code api} and {@code worker} profiles are used by default. To run something else, choose the profiles
 * yourself with {@code --spring.profiles.active=...}, the {@code spring.profiles.active} system property or the
 * {@code SPRING_PROFILES_ACTIVE} environment variable; the default is then not added.
 */
public class TestOksApplication {

    private static final String PROFILES_OPTION = "--spring.profiles.active";

    /** Other tests run without a job server (see config/application-worker.yml); the running application needs it. */
    private static final String BACKGROUND_JOBS = "--oks.test.background-jobs=true";

    /** Off in tests (see config/application.yml), on for the running application. */
    private static final String RATE_LIMIT = "--oks.platform.rate-limit.enabled=true";

    private static final String DEFAULT_PROFILES = PROFILES_OPTION + "=api,worker";

    public static void main(String[] args) {
        String[] effectiveArgs = withDefaultProfiles(
                args, System.getenv("SPRING_PROFILES_ACTIVE"), System.getProperty("spring.profiles.active"));
        SpringApplication.from(OksApplication::main)
                .with(TestcontainersConfiguration.class)
                .run(Stream.concat(Stream.of(BACKGROUND_JOBS, RATE_LIMIT), Arrays.stream(effectiveArgs))
                        .toArray(String[]::new));
    }

    /**
     * Adds the default profiles unless the caller already chose some. The default cannot be prepended
     * unconditionally: Spring joins repeated {@code --spring.profiles.active} options with commas (it would add
     * to the chosen profiles, not replace them), and a command-line option outranks the system property and the
     * environment variable (it would silently ignore them).
     */
    static String[] withDefaultProfiles(
            String[] args, @Nullable String environmentProfiles, @Nullable String systemPropertyProfiles) {
        boolean chosen = isSet(environmentProfiles)
                || isSet(systemPropertyProfiles)
                || Arrays.stream(args).anyMatch(TestOksApplication::isProfilesOption);
        return chosen
                ? args
                : Stream.concat(Stream.of(DEFAULT_PROFILES), Arrays.stream(args))
                        .toArray(String[]::new);
    }

    private static boolean isSet(@Nullable String value) {
        return value != null && !value.isBlank();
    }

    private static boolean isProfilesOption(String arg) {
        return arg.equals(PROFILES_OPTION) || arg.startsWith(PROFILES_OPTION + "=");
    }
}
