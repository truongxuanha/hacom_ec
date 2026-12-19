package vn.oks;

import java.util.stream.Stream;
import org.springframework.boot.SpringApplication;

/**
 * Runs the application against throwaway PostgreSQL and Valkey containers, without docker-compose.
 * <p>
 * The {@code local} profile is not activated: its settings point at the compose services. Pass
 * {@code --spring.profiles.active=...} to run a different role.
 */
public class TestOksApplication {

    private static final String DEFAULT_PROFILES = "--spring.profiles.active=api,worker";

    public static void main(String[] args) {
        // Later arguments win, so a profile passed on the command line replaces the default.
        String[] effectiveArgs =
                Stream.concat(Stream.of(DEFAULT_PROFILES), Stream.of(args)).toArray(String[]::new);
        SpringApplication.from(OksApplication::main)
                .with(TestcontainersConfiguration.class)
                .run(effectiveArgs);
    }
}
