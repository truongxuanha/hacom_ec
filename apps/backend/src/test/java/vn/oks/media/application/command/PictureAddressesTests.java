package vn.oks.media.application.command;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.PrintWriter;
import java.io.StringWriter;
import java.util.List;
import java.util.Objects;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.test.context.ConfigDataApplicationContextInitializer;
import org.springframework.boot.test.context.assertj.AssertableApplicationContext;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import vn.oks.media.MediaTestData;
import vn.oks.media.Picture;
import vn.oks.media.Picture.Variant;
import vn.oks.media.domain.Asset;
import vn.oks.media.domain.ContentHash;

/** The addresses of pictures, and which settings a role starts with, through the application.yml that ships. */
@ExtendWith(OutputCaptureExtension.class)
class PictureAddressesTests {

    private static final String HASH = "0123456789abcdef".repeat(4);

    private final ApplicationContextRunner application = new ApplicationContextRunner()
            .withInitializer(new ConfigDataApplicationContextInitializer())
            .withPropertyValues("spring.config.location=classpath:/")
            .withUserConfiguration(PictureAddresses.class);

    @Test
    void everySizeHasItsAddressUnderTheHash() {
        assertThat(pictureAt("https://pictures.example", asset(300, 200, List.of(160, 300), 300)))
                .isEqualTo(new Picture(
                        300,
                        200,
                        List.of(
                                new Variant(160, "https://pictures.example/i/" + HASH + "/160.avif"),
                                new Variant(300, "https://pictures.example/i/" + HASH + "/300.avif")),
                        "https://pictures.example/i/" + HASH + "/300.jpg"));
    }

    /** A page reserves the space of the picture it gets, not of the original nobody can fetch. */
    @ParameterizedTest
    @CsvSource({"4000, 3000, 960", "1281, 1000, 999", "50000, 10, 1"})
    void theSizeIsTheOneOfTheWidestFile(int width, int height, int shown) {
        Picture picture = pictureAt("https://pictures.example", asset(width, height, List.of(160, 1280), 1200));

        assertThat(picture.width()).isEqualTo(1280);
        assertThat(picture.height()).isEqualTo(shown);
        assertThat(picture.fallbackUrl()).endsWith("/1200.jpg");
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "https://pictures.example",
                "https://pictures.example:8443/shop/pictures",
                "http://localhost",
                "http://localhost:9000/pictures"
            })
    void anAddressWithOrWithoutAPathIsTakenAsItIs(String base) {
        assertThat(pictureAt(base, asset(300, 200, List.of(300), 300)).fallbackUrl())
                .isEqualTo(base + "/i/" + HASH + "/300.jpg");
    }

    @ParameterizedTest
    @ValueSource(strings = {"prod,api", "prod,worker"})
    void prodDoesNotStartWithoutTheAddress(String profiles) {
        for (String value : List.of("", " ")) {
            application
                    .withPropertyValues("spring.profiles.active=" + profiles, "OKS_MEDIA_PUBLIC_BASE_URL=" + value)
                    .run(context -> assertThat(startupFailure(context))
                            .contains("oks.media.public-base-url (OKS_MEDIA_PUBLIC_BASE_URL) must be set in prod"));
        }
        application
                .withPropertyValues("spring.profiles.active=" + profiles, "OKS_MEDIA_PUBLIC_BASE_URL=https://p.example")
                .run(context -> assertThat(context).hasNotFailed());
    }

    /** The role that migrates is given the variables of the database only. */
    @ParameterizedTest
    @ValueSource(strings = {"api", "worker", "prod,migrate"})
    void elsewhereItMayBeMissing(String profiles) {
        application.withPropertyValues("spring.profiles.active=" + profiles).run(context -> {
            assertThat(context).hasNotFailed();
            assertThat(context.getBean(PictureAddresses.class).configured()).isFalse();
        });
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "https://hidden.example/",
                "https://hidden.example/shop/",
                "http://hidden.example",
                "http://localhost.hidden.example",
                "ftp://hidden.example",
                "//hidden.example",
                "hidden.example",
                "https:///hidden",
                "https://user:hidden@pictures.example",
                "https://pictures.example?hidden=1",
                "https://pictures.example#hidden",
                "https://pictures.example:99999/hidden",
                "https://pictures.example/hid den"
            })
    void aWrongAddressStopsTheStartWithoutBeingShown(String base, CapturedOutput output) {
        application
                .withPropertyValues("spring.profiles.active=api", "OKS_MEDIA_PUBLIC_BASE_URL=" + base)
                .run(context -> assertThat(startupFailure(context))
                        .contains("oks.media.public-base-url")
                        .doesNotContain("hidden", "hid den"));
        assertThat(output).doesNotContain("hidden.example", "user:hidden", "hid den");
    }

    @Test
    void theSettingsDoNotShowTheAddress() {
        assertThat(MediaTestData.settings("https://user:password@pictures.example"))
                .asString()
                .contains("publicBaseUrl=hidden")
                .doesNotContain("password");
    }

    private Picture pictureAt(String base, Asset asset) {
        Picture[] picture = new Picture[1];
        application
                .withPropertyValues("spring.profiles.active=api", "OKS_MEDIA_PUBLIC_BASE_URL=" + base)
                .run(context -> {
                    PictureAddresses addresses = context.getBean(PictureAddresses.class);
                    assertThat(addresses.configured()).isTrue();
                    picture[0] = addresses.pictureOf(asset);
                });
        return picture[0];
    }

    private static Asset asset(int width, int height, List<Integer> widths, int fallbackWidth) {
        return new Asset(new ContentHash(HASH), width, height, widths, fallbackWidth);
    }

    /** As it is logged, with every cause. */
    private static String startupFailure(AssertableApplicationContext context) {
        assertThat(context).hasFailed();
        StringWriter report = new StringWriter();
        Objects.requireNonNull(context.getStartupFailure()).printStackTrace(new PrintWriter(report));
        return report.toString();
    }
}
