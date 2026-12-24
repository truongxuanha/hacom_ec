package vn.oks.catalog.adapter.in.startup;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.DefaultApplicationArguments;
import org.springframework.boot.test.context.ConfigDataApplicationContextInitializer;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import vn.oks.catalog.application.RebuildPagesJob;
import vn.oks.shared.jobs.BackgroundJob;
import vn.oks.shared.jobs.BackgroundJobs;

class RebuildPagesRunnerTests {

    @Test
    void theSettingLeavesOneJob() {
        assertThat(jobsAfterStart("worker", "OKS_REBUILD_PAGES=true")).containsExactly(new RebuildPagesJob());
    }

    /** Deployment tools pass a variable that is not set as an empty one. */
    @ParameterizedTest
    @ValueSource(strings = {"OKS_REBUILD_PAGES=false", "OKS_REBUILD_PAGES=", "SOMETHING_ELSE=true"})
    void withoutItThereIsNone(String variable) {
        assertThat(jobsAfterStart("worker", variable)).isEmpty();
    }

    private static List<BackgroundJob> jobsAfterStart(String role, String variable) {
        Enqueued jobs = new Enqueued();
        runner(role, variable, jobs)
                .run(context -> context.getBean(RebuildPagesRunner.class).run(new DefaultApplicationArguments()));
        return jobs.enqueued;
    }

    @Test
    void theApiDoesNotAskForIt() {
        runner("api", "OKS_REBUILD_PAGES=true", new Enqueued())
                .run(context -> assertThat(context).hasNotFailed().doesNotHaveBean(RebuildPagesRunner.class));
    }

    private static ApplicationContextRunner runner(String role, String variable, Enqueued jobs) {
        return new ApplicationContextRunner()
                .withInitializer(new ConfigDataApplicationContextInitializer())
                .withPropertyValues("spring.config.location=classpath:/", "spring.profiles.active=" + role, variable)
                .withBean(BackgroundJobs.class, () -> jobs)
                .withUserConfiguration(RebuildPagesRunner.class);
    }

    private static final class Enqueued implements BackgroundJobs {

        private final List<BackgroundJob> enqueued = new ArrayList<>();

        @Override
        public void enqueue(BackgroundJob job) {
            enqueued.add(job);
        }

        @Override
        public void scheduleRecurring(String id, String cron, BackgroundJob job) {
            throw new UnsupportedOperationException();
        }
    }
}
