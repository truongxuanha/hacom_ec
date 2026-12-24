package vn.oks.media.adapter.out;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.PrintWriter;
import java.io.StringWriter;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.convert.ApplicationConversionService;
import org.springframework.boot.test.context.ConfigDataApplicationContextInitializer;
import org.springframework.boot.test.context.assertj.AssertableApplicationContext;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import vn.oks.media.MediaProperties;
import vn.oks.media.application.port.out.PictureRenderer;
import vn.oks.media.application.port.out.PictureRenderer.Format;
import vn.oks.media.application.port.out.PictureSource;
import vn.oks.media.application.port.out.PictureStore;
import vn.oks.media.domain.ContentHash;

/** Which settings a worker starts with, through the variables and the application.yml that ship. Nothing listens anywhere. */
@ExtendWith(OutputCaptureExtension.class)
class MediaAdaptersConfigurationTests {

    private static final Map<String, String> ALL = Map.of(
            "OKS_MEDIA_STORAGE_ENDPOINT", "http://localhost:1",
            "OKS_MEDIA_STORAGE_ACCESS_KEY", "hidden-access-key",
            "OKS_MEDIA_STORAGE_SECRET_KEY", "hidden-secret-key",
            "OKS_MEDIA_STORAGE_ORIGINALS_BUCKET", "originals",
            "OKS_MEDIA_STORAGE_PICTURES_BUCKET", "pictures",
            "OKS_MEDIA_IMGPROXY_URL", "http://localhost:1",
            "OKS_MEDIA_IMGPROXY_SECRET", "hidden-secret-of-imgproxy-0123456789");

    private final ApplicationContextRunner application = new ApplicationContextRunner()
            .withInitializer(new ConfigDataApplicationContextInitializer())
            .withInitializer(
                    context -> context.getEnvironment().setConversionService(new ApplicationConversionService()))
            .withPropertyValues("spring.config.location=classpath:/")
            .withUserConfiguration(MediaAdaptersConfiguration.class);
    private final ApplicationContextRunner local = application.withPropertyValues("spring.profiles.active=worker");
    private final ApplicationContextRunner prod = application.withPropertyValues("spring.profiles.active=prod,worker");

    @Test
    void prodStartsWithEverythingSetAndNothingListening() {
        with(prod, ALL).run(context -> {
            assertThat(context).hasNotFailed();
            assertThat(context.getBean(PictureSource.class).configured()).isTrue();
            assertThat(context.getBean(PictureStore.class).configured()).isTrue();
            assertThat(context.getBean(PictureRenderer.class).configured()).isTrue();
        });
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "OKS_MEDIA_STORAGE_ENDPOINT",
                "OKS_MEDIA_STORAGE_ACCESS_KEY",
                "OKS_MEDIA_STORAGE_SECRET_KEY",
                "OKS_MEDIA_STORAGE_ORIGINALS_BUCKET",
                "OKS_MEDIA_STORAGE_PICTURES_BUCKET",
                "OKS_MEDIA_IMGPROXY_URL",
                "OKS_MEDIA_IMGPROXY_SECRET",
                "OKS_MEDIA_ALLOWED_HOSTS"
            })
    void prodNeedsEachOfThemAndOtherPlacesDoNot(String variable, CapturedOutput output) {
        Map<String, String> settings = changed(variable, " ");

        with(prod, settings)
                .run(context ->
                        assertThat(startupFailure(context)).contains("(" + variable + ")", "must be set in prod"));
        with(local, settings).run(context -> {
            assertThat(context).hasNotFailed();
            assertThat(context.getBean(PictureSource.class).configured()
                            && context.getBean(PictureStore.class).configured()
                            && context.getBean(PictureRenderer.class).configured())
                    .isFalse();
        });
        assertThat(output).doesNotContain("hidden");
    }

    @Test
    void outsideProdNothingIsNeededAndNothingIsSaid(CapturedOutput output) {
        local.run(context -> {
            assertThat(context).hasNotFailed();
            PictureStore store = context.getBean(PictureStore.class);
            PictureRenderer renderer = context.getBean(PictureRenderer.class);
            assertThat(store.configured()).isFalse();
            assertThat(renderer.configured()).isFalse();

            ContentHash hash = new ContentHash("0123456789abcdef".repeat(4));
            assertThatThrownBy(() -> store.storeOriginal(hash, new byte[0], "image/png"))
                    .isInstanceOf(IllegalStateException.class);
            assertThatThrownBy(() -> store.publish("i/x/160.avif", new byte[0], "image/avif"))
                    .isInstanceOf(IllegalStateException.class);
            assertThatThrownBy(() -> renderer.render(hash, 160, Format.AVIF)).isInstanceOf(IllegalStateException.class);
        });
        assertThat(output).doesNotContain("oks.media");
    }

    /** Somebody meant to set it up; without a word the pictures would just never come. */
    @Test
    void outsideProdHalfOfItIsMentioned(CapturedOutput output) {
        with(local, changed("OKS_MEDIA_STORAGE_SECRET_KEY", ""))
                .run(context -> assertThat(context).hasNotFailed());

        assertThat(output)
                .contains("oks.media.storage.secret-key (OKS_MEDIA_STORAGE_SECRET_KEY)")
                .doesNotContain("OKS_MEDIA_STORAGE_ACCESS_KEY", "hidden");
    }

    @ParameterizedTest
    @CsvSource({
        "OKS_MEDIA_STORAGE_ENDPOINT, hidden.example",
        "OKS_MEDIA_STORAGE_ENDPOINT, https://hidden.example/",
        "OKS_MEDIA_STORAGE_ENDPOINT, https://user:hidden@storage.example",
        "OKS_MEDIA_STORAGE_ENDPOINT, https://hidden.example/bucket",
        "OKS_MEDIA_STORAGE_ENDPOINT, https://hidden.example:99999",
        "OKS_MEDIA_STORAGE_ENDPOINT, s3://hidden",
        "OKS_MEDIA_STORAGE_REGION, hidden region",
        "OKS_MEDIA_STORAGE_ACCESS_KEY, hidden key",
        "OKS_MEDIA_STORAGE_SECRET_KEY, hidden key",
        "OKS_MEDIA_STORAGE_ORIGINALS_BUCKET, hidden/originals",
        "OKS_MEDIA_STORAGE_PICTURES_BUCKET, Hidden",
        "OKS_MEDIA_IMGPROXY_URL, http://hidden.example/unsafe",
        "OKS_MEDIA_IMGPROXY_SECRET, hidden-and-too-short",
        "OKS_MEDIA_ALLOWED_HOSTS, https://hidden.example",
        "OKS_MEDIA_ALLOWED_HOSTS, 'bizweb.dktcdn.net,hidden.example:8443'",
        "OKS_MEDIA_ALLOWED_HOSTS, hidden.example/a",
        "OKS_MEDIA_ALLOWED_HOSTS, *.hidden.example",
        "OKS_MEDIA_ALLOWED_HOSTS, localhost",
        "OKS_MEDIA_ALLOWED_HOSTS, 127.0.0.1",
        "OKS_MEDIA_ALLOWED_HOSTS, [::1]"
    })
    void aValueThatCannotWorkStopsTheWorkerWithoutBeingShown(String variable, String value, CapturedOutput output) {
        with(local, changed(variable, value))
                .run(context -> assertThat(startupFailure(context))
                        .contains("(" + variable + ") must")
                        .doesNotContain("hidden", "Hidden", value));
        assertThat(output).doesNotContain("hidden", "Hidden");
    }

    /** The originals would be public. */
    @Test
    void oneBucketForBothIsRefused() {
        with(local, changed("OKS_MEDIA_STORAGE_ORIGINALS_BUCKET", "pictures"))
                .run(context -> assertThat(startupFailure(context)).contains("must be two different buckets"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"connect-timeout", "fetch-timeout", "render-timeout", "storage-timeout"})
    void aTimeLimitHasToBeOne(String limit) {
        with(local, ALL)
                .withPropertyValues("oks.media." + limit + "=0s")
                .run(context ->
                        assertThat(startupFailure(context)).contains("oks.media." + limit + " must be positive"));
    }

    /** One picture has to be done before its lease of five minutes ends: 2 fetches, 7 renderings, 8 writes. */
    @Test
    void theTimeLimitsFitIntoTheLeaseOfAPicture() {
        local.run(context -> {
            MediaProperties settings = context.getBean(MediaProperties.class);
            assertThat(settings.fetchTimeout()
                            .multipliedBy(2)
                            .plus(settings.renderTimeout().multipliedBy(7))
                            .plus(settings.storageTimeout().multipliedBy(8)))
                    .isLessThan(Duration.ofMinutes(5));
        });
    }

    /** The api is not given the keys, and a mistake in what does not concern it does not stop it. */
    @Test
    void theApiReadsNoneOfThis() {
        application
                .withPropertyValues("spring.profiles.active=prod,api", "OKS_MEDIA_STORAGE_ENDPOINT=wrong")
                .run(context -> assertThat(context)
                        .hasNotFailed()
                        .doesNotHaveBean(PictureSource.class)
                        .doesNotHaveBean(PictureStore.class)
                        .doesNotHaveBean(PictureRenderer.class));
    }

    @Test
    void theSettingsKeepTheirSecretsWhenPrinted() {
        with(prod, ALL)
                .run(context -> assertThat(context.getBean(MediaProperties.class))
                        .asString()
                        .contains("accessKey=hidden", "secretKey=hidden", "secret=hidden")
                        .doesNotContain("hidden-"));
    }

    private static ApplicationContextRunner with(ApplicationContextRunner runner, Map<String, String> settings) {
        return runner.withPropertyValues(settings.entrySet().stream()
                .map(setting -> setting.getKey() + "=" + setting.getValue())
                .toArray(String[]::new));
    }

    private static Map<String, String> changed(String variable, String value) {
        Map<String, String> settings = new LinkedHashMap<>(ALL);
        settings.put(variable, value);
        return settings;
    }

    /** As it is logged, with every cause. */
    private static String startupFailure(AssertableApplicationContext context) {
        assertThat(context).hasFailed();
        StringWriter report = new StringWriter();
        Objects.requireNonNull(context.getStartupFailure()).printStackTrace(new PrintWriter(report));
        return report.toString();
    }
}
