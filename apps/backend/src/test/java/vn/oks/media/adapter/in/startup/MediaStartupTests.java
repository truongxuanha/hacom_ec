package vn.oks.media.adapter.in.startup;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.DefaultApplicationArguments;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.ConfigDataApplicationContextInitializer;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import vn.oks.media.MediaProperties;
import vn.oks.media.MediaStorageTest;
import vn.oks.media.MediaTestData;
import vn.oks.media.application.ClaimedSource;
import vn.oks.media.application.ProcessPicturesJob;
import vn.oks.media.application.command.RetryRejectedPictures;
import vn.oks.media.application.port.out.PictureQueue;
import vn.oks.shared.jobs.BackgroundJob;
import vn.oks.shared.jobs.BackgroundJobs;

@MediaStorageTest(roles = "worker")
class MediaStartupTests {

    @Autowired
    private RetryRejectedPictures retryRejected;

    @Autowired
    private PictureQueue queue;

    @Autowired
    private MediaTestData data;

    @Autowired
    private PlatformTransactionManager transactions;

    @BeforeEach
    void aRejectedPicture() {
        data.clear();
        new TransactionTemplate(transactions)
                .executeWithoutResult(status -> queue.register(List.of("https://source.example/a.jpg")));
        queue.reject(queue.claim().orElseThrow(), "Not a picture");
    }

    @AfterEach
    void leaveNoJobs() {
        data.clear();
    }

    @Test
    void theQueueIsWorkedOnEveryFiveMinutes() {
        Schedules schedules = new Schedules();

        start(schedules, "false");

        assertThat(schedules.scheduled)
                .containsExactly("media.process-pictures */5 * * * * " + new ProcessPicturesJob());
        assertThat(queue.claim()).isEmpty();
        assertThat(data.jobs()).isZero();
    }

    @Test
    void rejectedPicturesAreTriedAgainWhenTheSettingSaysSo() {
        start(new Schedules(), "true");

        assertThat(queue.claim()).map(ClaimedSource::attempts).contains(1);
        assertThat(data.jobs()).isOne();
    }

    /** Deployment tools pass a variable that is not set as an empty one. */
    @ParameterizedTest
    @CsvSource({"true, true", "false, false", "'', false"})
    void theSettingIsAVariable(String value, boolean expected) {
        settings("OKS_RETRY_PICTURES=" + value)
                .run(context -> assertThat(
                                context.getBean(MediaProperties.class).retryRejected())
                        .isEqualTo(expected));
    }

    private void start(BackgroundJobs schedules, String retry) {
        settings("OKS_RETRY_PICTURES=" + retry)
                .run(context -> new MediaStartup(context.getBean(MediaProperties.class), schedules, retryRejected)
                        .run(new DefaultApplicationArguments()));
    }

    private static ApplicationContextRunner settings(String variable) {
        return new ApplicationContextRunner()
                .withInitializer(new ConfigDataApplicationContextInitializer())
                .withPropertyValues("spring.config.location=classpath:/", "spring.profiles.active=api", variable)
                .withUserConfiguration(Settings.class);
    }

    @EnableConfigurationProperties(MediaProperties.class)
    static class Settings {}

    private static final class Schedules implements BackgroundJobs {

        private final List<String> scheduled = new ArrayList<>();

        @Override
        public void enqueue(BackgroundJob job) {
            throw new UnsupportedOperationException();
        }

        @Override
        public void scheduleRecurring(String id, String cron, BackgroundJob job) {
            scheduled.add(id + " " + cron + " " + job);
        }
    }
}
