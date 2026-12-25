package vn.oks.media.adapter.in.startup;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.TimeUnit;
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
        reject("https://source.example/a.jpg");
    }

    @AfterEach
    void leaveNoJobs() {
        data.clear();
    }

    @Test
    void theQueueIsWorkedOnEveryFiveMinutes() {
        Schedules schedules = new Schedules(new CyclicBarrier(1));

        start(schedules, "false");

        assertThat(schedules.scheduled)
                .containsExactly("media.process-pictures */5 * * * * " + new ProcessPicturesJob());
        // Not only in five minutes, and not only once the schedule runs again: see MediaStartup.
        assertThat(schedules.enqueued).containsExactly(new ProcessPicturesJob());
        assertThat(queue.claim()).isEmpty();
        assertThat(data.jobs()).isZero();
    }

    @Test
    void rejectedPicturesAreTriedAgainWhenTheSettingSaysSo() {
        start(new Schedules(new CyclicBarrier(1)), "true");

        assertThat(queue.claim()).map(ClaimedSource::attempts).contains(1);
        assertThat(data.jobs()).isOne();
    }

    /** As in a deployment with two instances. */
    @Test
    void twoWorkersThatStartAtOnceResetThePicturesOnce() throws Exception {
        for (int round = 0; round < 10; round++) {
            data.clear();
            reject("https://source.example/a.jpg", "https://source.example/b.jpg", "https://source.example/c.jpg");
            CyclicBarrier together = new CyclicBarrier(2);
            Runnable worker = () -> start(new Schedules(together), "true");

            CompletableFuture<Void> other = CompletableFuture.runAsync(worker);
            worker.run();
            other.get(30, TimeUnit.SECONDS);

            assertThat(data.count("sources where status = 'PENDING' and attempts = 0 and reason is null"))
                    .isEqualTo(3);
            assertThat(data.jobs()).isBetween(1, 2);
            for (int i = 0; i < 3; i++) {
                ClaimedSource claimed = queue.claim().orElseThrow();
                assertThat(claimed.attempts()).isOne();
                queue.finish(claimed, MediaTestData.asset('a'));
            }
            assertThat(queue.claim()).isEmpty();
        }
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

    private void reject(String... urls) {
        new TransactionTemplate(transactions).executeWithoutResult(status -> queue.register(List.of(urls)));
        for (int i = 0; i < urls.length; i++) {
            queue.reject(queue.claim().orElseThrow(), "Not a picture");
        }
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
        private final List<BackgroundJob> enqueued = new ArrayList<>();
        private final CyclicBarrier together;

        /** @param together where a worker waits for the others that start with it */
        Schedules(CyclicBarrier together) {
            this.together = together;
        }

        @Override
        public void enqueue(BackgroundJob job) {
            enqueued.add(job);
        }

        @Override
        public void scheduleRecurring(String id, String cron, BackgroundJob job) {
            scheduled.add(id + " " + cron + " " + job);
            try {
                together.await(10, TimeUnit.SECONDS);
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
        }
    }
}
