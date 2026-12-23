package vn.oks.platform.jobs;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

class DashboardCredentialsCheckTests {

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withUserConfiguration(DashboardCredentialsCheck.class)
            .withPropertyValues("spring.profiles.active=worker", "jobrunr.dashboard.enabled=true");

    @Test
    void startsWithBothCredentials() {
        runner.withPropertyValues("jobrunr.dashboard.username=ops", "jobrunr.dashboard.password=secret")
                .run(context -> assertThat(context).hasNotFailed());
    }

    /** An unset variable stays "${...}" for JobRunr, a password anyone can guess; a blank one removes the login. */
    @ParameterizedTest
    @ValueSource(strings = {"${JOBRUNR_DASHBOARD_PASSWORD_THAT_IS_NOT_SET}", "", " "})
    void refusesAMissingPassword(String password) {
        runner.withPropertyValues("jobrunr.dashboard.username=ops", "jobrunr.dashboard.password=" + password)
                .run(context -> assertThat(context).hasFailed());
    }

    @Test
    void refusesAMissingUsername() {
        runner.withPropertyValues("jobrunr.dashboard.password=secret")
                .run(context -> assertThat(context).hasFailed());
    }

    @Test
    void asksNothingWhenThereIsNoDashboard() {
        runner.withPropertyValues("jobrunr.dashboard.enabled=false")
                .run(context -> assertThat(context).hasNotFailed());
    }
}
