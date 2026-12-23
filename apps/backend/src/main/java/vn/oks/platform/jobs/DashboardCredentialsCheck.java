package vn.oks.platform.jobs;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;
import vn.oks.shared.runtime.WorkerRole;

/**
 * Stops the start of a worker whose JobRunr dashboard has no real login. JobRunr serves the dashboard without one when
 * the username or password is blank, and takes an unset {@code ${VARIABLE}} as that literal text.
 */
@Configuration(proxyBeanMethods = false)
@WorkerRole
@ConditionalOnProperty(name = "jobrunr.dashboard.enabled", havingValue = "true")
class DashboardCredentialsCheck {

    DashboardCredentialsCheck(Environment environment) {
        require(environment, "jobrunr.dashboard.username");
        require(environment, "jobrunr.dashboard.password");
    }

    private static void require(Environment environment, String property) {
        // Throws by itself for a variable without value; property binding would have kept the "${...}" text.
        String value = environment.getProperty(property);
        if (value == null || value.isBlank()) {
            throw new IllegalStateException(property + " must be set while the JobRunr dashboard is enabled");
        }
    }
}
