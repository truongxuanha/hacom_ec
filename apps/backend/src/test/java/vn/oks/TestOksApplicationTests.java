package vn.oks;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.core.env.SimpleCommandLinePropertySource;

/**
 * The dev entry point adds the {@code api,worker} profiles only when the caller did not choose profiles.
 */
class TestOksApplicationTests {

    private static final String ACTIVE = "spring.profiles.active";

    @Test
    void repeatedProfileOptionsAreMergedNotOverridden() {
        // Why the default cannot simply be prepended: Spring joins repeated option values with commas.
        SimpleCommandLinePropertySource source = new SimpleCommandLinePropertySource(
                "--spring.profiles.active=api,worker", "--spring.profiles.active=migrate");

        assertThat(source.getProperty(ACTIVE)).isEqualTo("api,worker,migrate");
    }

    @Test
    void addsDefaultProfilesWhenNoneAreChosen() {
        assertThat(TestOksApplication.withDefaultProfiles(new String[] {"--server.port=9000"}, null, null))
                .containsExactly("--spring.profiles.active=api,worker", "--server.port=9000");
    }

    @Test
    void keepsExplicitCommandLineProfilesAsTheOnlyProfiles() {
        String[] args = {"--spring.profiles.active=migrate"};

        String[] effective = TestOksApplication.withDefaultProfiles(args, null, null);

        assertThat(effective).containsExactly("--spring.profiles.active=migrate");
        assertThat(new SimpleCommandLinePropertySource(effective).getProperty(ACTIVE))
                .isEqualTo("migrate");
    }

    @Test
    void leavesProfilesAloneWhenEnvironmentVariableIsSet() {
        assertThat(TestOksApplication.withDefaultProfiles(new String[0], "worker", null))
                .isEmpty();
    }

    @Test
    void leavesProfilesAloneWhenSystemPropertyIsSet() {
        assertThat(TestOksApplication.withDefaultProfiles(new String[0], null, "worker"))
                .isEmpty();
    }

    @Test
    void blankEnvironmentValueDoesNotCountAsChosenProfiles() {
        assertThat(TestOksApplication.withDefaultProfiles(new String[0], " ", ""))
                .containsExactly("--spring.profiles.active=api,worker");
    }
}
