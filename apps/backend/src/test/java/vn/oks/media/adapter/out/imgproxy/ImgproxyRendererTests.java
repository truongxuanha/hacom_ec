package vn.oks.media.adapter.out.imgproxy;

import static java.nio.charset.StandardCharsets.ISO_8859_1;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.awt.Color;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.time.Duration;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.testcontainers.containers.GenericContainer;
import vn.oks.media.MediaProperties.Imgproxy;
import vn.oks.media.PictureFiles;
import vn.oks.media.adapter.out.storage.S3PictureStore;
import vn.oks.media.application.RejectedPicture;
import vn.oks.media.application.UnavailableService;
import vn.oks.media.application.port.out.PictureRenderer.Format;
import vn.oks.media.application.port.out.PictureRenderer.Rendered;
import vn.oks.media.domain.ContentHash;
import vn.oks.platform.http.OutgoingHttp;
import vn.oks.platform.security.Sha256;
import vn.oks.testsupport.FakeServer;
import vn.oks.testsupport.FakeServer.Answer;
import vn.oks.testsupport.FakeServer.Request;
import vn.oks.testsupport.MediaContainers;

/** With imgproxy itself, reading from the object storage, wherever it matters what it does. */
@ExtendWith(OutputCaptureExtension.class)
class ImgproxyRendererTests {

    private static final Duration LONG = Duration.ofSeconds(30);
    private static final ContentHash HASH = new ContentHash("0123456789abcdef".repeat(4));
    private static final String SECRET = "hidden-secret-of-32-characters-or-more";

    @ParameterizedTest
    @EnumSource(Format.class)
    void aPictureIsTurnedUprightAndForgetsWhereItWasTaken(Format format) throws IOException {
        String original = text(PictureFiles.read("sideways-with-position.jpg"));
        assertThat(original).contains("SecretCameraMaker");
        assertThat(hasPosition(original)).isTrue();

        Rendered picture = render("sideways-with-position.jpg", 1280, format);

        assertThat(picture.width()).isEqualTo(400);
        assertThat(picture.height()).isEqualTo(600);
        assertSize(picture, format, 400, 600);
        assertThat(text(picture.content()).contains("SecretCameraMaker")).isFalse();
        assertThat(hasPosition(text(picture.content()))).isFalse();
    }

    /** The stored original is sideways: its red corner is at the top left, and at the top right once it is upright. */
    @Test
    void uprightIsTheRightWayRound() throws IOException {
        BufferedImage picture = jpeg(render("sideways-with-position.jpg", 1200, Format.JPEG));

        assertThat(new Color(picture.getRGB(380, 20)).getRed()).isGreaterThan(180);
        assertThat(new Color(picture.getRGB(20, 20)).getRed()).isLessThan(90);
    }

    @ParameterizedTest
    @EnumSource(Format.class)
    void aPictureIsMadeSmaller(Format format) throws IOException {
        Rendered picture = render("sideways-with-position.jpg", 160, format);

        assertThat(picture.width()).isEqualTo(160);
        assertThat(picture.height()).isEqualTo(240);
        assertSize(picture, format, 160, 240);
    }

    @ParameterizedTest
    @EnumSource(Format.class)
    void aNarrowPictureIsNotMadeLarger(Format format) throws IOException {
        Rendered picture = render("narrow.jpg", 160, format);

        assertThat(picture.width()).isEqualTo(100);
        assertThat(picture.height()).isEqualTo(60);
        assertSize(picture, format, 100, 60);
    }

    @Test
    void whatIsTransparentBecomesWhiteInAJpeg() throws IOException {
        BufferedImage picture = jpeg(render("transparent.png", 1200, Format.JPEG));

        Color transparent = new Color(picture.getRGB(20, 50));
        assertThat(List.of(transparent.getRed(), transparent.getGreen(), transparent.getBlue()))
                .allSatisfy(part -> assertThat(part).isGreaterThan(245));
        assertThat(new Color(picture.getRGB(180, 50)).getGreen()).isLessThan(60);
    }

    @Test
    void transparencyIsKeptInAnAvif() throws IOException {
        String alpha = "urn:mpeg:mpegB:cicp:systems:auxiliary:alpha";

        assertThat(text(render("transparent.png", 160, Format.AVIF).content())).contains(alpha);
        assertThat(text(render("narrow.jpg", 160, Format.AVIF).content())).doesNotContain(alpha);
    }

    @Test
    void anAnimationBecomesItsFirstFrame() throws IOException {
        Rendered avif = render("animated.gif", 1280, Format.AVIF);
        BufferedImage jpeg = jpeg(render("animated.gif", 1200, Format.JPEG));

        // The brand of a still picture; a sequence would be avis.
        assertThat(text(avif.content()).substring(4, 12)).isEqualTo("ftypavif");
        assertSize(avif, Format.AVIF, 120, 80);
        // Not the frames below each other, and the red one of the three.
        assertThat(jpeg.getHeight()).isEqualTo(80);
        assertThat(new Color(jpeg.getRGB(60, 40)).getRed()).isGreaterThan(150);
    }

    @Test
    void aDamagedFileIsRejected() {
        byte[] file = PictureFiles.read("baseline.jpg");
        byte[] half = Arrays.copyOf(file, file.length / 2);

        assertThatThrownBy(() -> render(half, 160, Format.AVIF)).isInstanceOf(RejectedPicture.class);
    }

    /** What imgproxy answers 500 to. No outage does that, so the next picture has to get its turn. */
    @Test
    void aFileImgproxyFailsOnIsAFailureOfThisPictureOnly() {
        byte[] png = PictureFiles.read("plain.png");
        Arrays.fill(png, 40, png.length, (byte) 0);
        byte[] webp = PictureFiles.read("lossy.webp");
        byte[] half = Arrays.copyOf(webp, webp.length / 2);

        for (byte[] file : List.of(png, half)) {
            assertThatThrownBy(() -> render(file, 160, Format.AVIF))
                    .isInstanceOf(IOException.class)
                    .hasNoCause()
                    .hasMessage("imgproxy: status 500");
        }
    }

    /** 54 million pixels, and 50 million are allowed. */
    @Test
    void aPictureWithTooManyPixelsIsRejected() throws IOException {
        ByteArrayOutputStream file = new ByteArrayOutputStream();
        ImageIO.write(new BufferedImage(9000, 6000, BufferedImage.TYPE_BYTE_BINARY), "png", file);

        assertThatThrownBy(() -> render(file.toByteArray(), 160, Format.AVIF)).isInstanceOf(RejectedPicture.class);
    }

    @Test
    void anOriginalThatIsNotStoredIsNotTheFaultOfThePicture() {
        assertThatThrownBy(() -> renderer(MediaContainers.imgproxy(), LONG).render(HASH, 160, Format.AVIF))
                .isInstanceOf(UnavailableService.class)
                .hasMessage("imgproxy: status 404");
    }

    @Test
    void aStorageThatImgproxyCannotReachIsNotTheFaultOfThePicture() {
        try (GenericContainer<?> imgproxy = MediaContainers.newImgproxy("http://localhost:1")) {
            imgproxy.start();

            assertThatThrownBy(() ->
                            renderer(MediaContainers.settingsOf(imgproxy), LONG).render(HASH, 160, Format.AVIF))
                    .isInstanceOf(UnavailableService.class);
        }
    }

    @Test
    void aWrongSecretIsNotTheFaultOfThePicture() {
        Imgproxy settings = new Imgproxy(MediaContainers.imgproxy().url(), SECRET);

        assertThatThrownBy(() -> renderer(settings, LONG).render(HASH, 160, Format.AVIF))
                .isInstanceOf(UnavailableService.class)
                .hasMessage("imgproxy: status 403");
    }

    @Test
    void theRequestSaysWhatIsWanted() throws IOException {
        List<Request> journal = new CopyOnWriteArrayList<>();
        Answer answer = new Answer(200, "file", Map.of("X-Result-Width", "160", "X-Result-Height", "90"));
        try (FakeServer server = new FakeServer("imgproxy", journal, request -> answer)) {
            ImgproxyRenderer renderer = renderer(new Imgproxy(server.origin(), SECRET), LONG);
            assertThat(renderer.configured()).isTrue();
            Rendered picture = renderer.render(HASH, 160, Format.AVIF);
            renderer.render(HASH, 1200, Format.JPEG);

            assertThat(picture.content()).asString().isEqualTo("file");
            assertThat(picture.width()).isEqualTo(160);
            assertThat(picture.height()).isEqualTo(90);
        }
        String source = "/plain/s3://oks-originals/" + HASH;
        assertThat(journal)
                .extracting(Request::path)
                .containsExactly(
                        "/unsafe/rs:fit:160:0:0/ar:1/sm:1/kcr:0/scp:1" + source + "@avif",
                        "/unsafe/rs:fit:1200:0:0/ar:1/sm:1/kcr:0/scp:1/bg:ffffff" + source + "@jpg");
        assertThat(journal)
                .allSatisfy(
                        request -> assertThat(request.headers()).containsEntry("authorization", "Bearer " + SECRET));
    }

    @ParameterizedTest
    @ValueSource(ints = {400, 401, 404, 429, 501, 502, 503, 504})
    void anyOtherAnswerThanARejectionMeansItIsUnavailable(int status, CapturedOutput output) throws IOException {
        assertUnavailable(Answer.of(status, SECRET), "imgproxy: status " + status);
        assertThat(output).doesNotContain(SECRET);
    }

    /** A setting of imgproxy that is missing, which would otherwise show as pictures of no size. */
    @Test
    void anAnswerWithoutTheSizeNamesTheSetting() throws IOException {
        assertUnavailable(Answer.of(200, "file"), "IMGPROXY_ENABLE_DEBUG_HEADERS");
        assertUnavailable(
                new Answer(200, "file", Map.of("X-Result-Width", "wide", "X-Result-Height", "0")),
                "IMGPROXY_ENABLE_DEBUG_HEADERS");
    }

    @Test
    void noAnswerMeansItIsUnavailable() throws IOException {
        FakeServer server = new FakeServer("imgproxy", new CopyOnWriteArrayList<>(), request -> Answer.status(200));
        Imgproxy settings = new Imgproxy(server.origin(), SECRET);
        server.behave(request -> server.never());
        assertUnavailable(settings, Duration.ofMillis(300), "imgproxy: no answer (");

        server.close();
        assertUnavailable(settings, LONG, "imgproxy: no answer (");
    }

    private static void assertUnavailable(Answer answer, String message) throws IOException {
        try (FakeServer server = new FakeServer("imgproxy", new CopyOnWriteArrayList<>(), request -> answer)) {
            assertUnavailable(new Imgproxy(server.origin(), SECRET), LONG, message);
        }
    }

    private static void assertUnavailable(Imgproxy settings, Duration timeout, String message) {
        assertThatThrownBy(() -> renderer(settings, timeout).render(HASH, 160, Format.AVIF))
                .isInstanceOf(UnavailableService.class)
                .hasNoCause()
                .hasMessageContaining(message)
                .hasMessageNotContaining(SECRET);
    }

    private static Rendered render(String file, int maxWidth, Format format) throws IOException {
        return render(PictureFiles.read(file), maxWidth, format);
    }

    private static Rendered render(byte[] file, int maxWidth, Format format) throws IOException {
        ContentHash hash = new ContentHash(Sha256.hex(file));
        try (S3PictureStore store = new S3PictureStore(MediaContainers.storage(), LONG, LONG)) {
            store.storeOriginal(hash, file, "application/octet-stream");
        }
        return renderer(MediaContainers.imgproxy(), LONG).render(hash, maxWidth, format);
    }

    private static ImgproxyRenderer renderer(Imgproxy settings, Duration timeout) {
        return new ImgproxyRenderer(settings, MediaContainers.ORIGINALS, OutgoingHttp.client(LONG, timeout));
    }

    /** What the file itself says, and not the headers. */
    private static void assertSize(Rendered picture, Format format, int width, int height) throws IOException {
        if (format == Format.JPEG) {
            BufferedImage image = jpeg(picture);
            assertThat(List.of(image.getWidth(), image.getHeight())).containsExactly(width, height);
            return;
        }
        // The property "ispe" has its version, the width and the height, of four bytes each.
        int size = text(picture.content()).indexOf("ispe");
        assertThat(size).isPositive();
        ByteBuffer file = ByteBuffer.wrap(picture.content());
        assertThat(List.of(file.getInt(size + 8), file.getInt(size + 12))).containsExactly(width, height);
    }

    /**
     * Whether there is a pointer to a block of GPS data: the tag 0x8825 with one number of four bytes, in either byte order.
     * The word Exif proves nothing: a result may have such a block of its own, with its size and resolution.
     */
    private static boolean hasPosition(String file) {
        return file.contains("\u0088%\0\u0004\0\0\0\u0001") || file.contains("%\u0088\u0004\0\u0001\0\0\0");
    }

    private static BufferedImage jpeg(Rendered picture) throws IOException {
        assertThat(text(picture.content())).startsWith("\u00ff\u00d8\u00ff");
        return ImageIO.read(new ByteArrayInputStream(picture.content()));
    }

    private static String text(byte[] file) {
        return new String(file, ISO_8859_1);
    }
}
