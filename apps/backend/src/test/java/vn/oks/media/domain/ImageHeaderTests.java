package vn.oks.media.domain;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;

import java.util.Arrays;
import java.util.Optional;
import java.util.Random;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import vn.oks.media.PictureFiles;
import vn.oks.media.domain.ImageHeader.Type;

class ImageHeaderTests {

    @ParameterizedTest
    @CsvSource({
        "baseline.jpg, JPEG, 31, 17",
        "progressive.jpg, JPEG, 31, 17",
        "sideways-with-position.jpg, JPEG, 600, 400",
        "plain.png, PNG, 31, 17",
        "animated.gif, GIF, 120, 80",
        "lossy.webp, WEBP, 31, 17",
        "lossless.webp, WEBP, 31, 17",
        "extended.webp, WEBP, 31, 17"
    })
    void typeAndSizeAreReadFromTheFile(String file, Type type, int width, int height) {
        assertThat(ImageHeader.read(PictureFiles.read(file))).contains(new ImageHeader(type, width, height));
    }

    /** Wherever the file ends: either the size had been told by then, or there is no answer. */
    @ParameterizedTest
    @ValueSource(
            strings = {
                "baseline.jpg",
                "progressive.jpg",
                "plain.png",
                "animated.gif",
                "lossy.webp",
                "lossless.webp",
                "extended.webp"
            })
    void aFileThatEndsEarlyHasNoWrongSize(String name) {
        byte[] file = PictureFiles.read(name);
        Optional<ImageHeader> whole = ImageHeader.read(file);

        for (int length = 0; length < file.length; length++) {
            Optional<ImageHeader> cut = ImageHeader.read(Arrays.copyOf(file, length));
            if (cut.isPresent()) {
                assertThat(cut).as("%s bytes", length).isEqualTo(whole);
            }
        }
        assertThat(ImageHeader.read(Arrays.copyOf(file, 9))).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "",
                "<svg xmlns=\"http://www.w3.org/2000/svg\" width=\"10\" height=\"10\"/>",
                "<!DOCTYPE html><html><body>Not found</body></html>",
                "RIFF----WAVEfmt and what else a sound has in it",
                "GIF90a and more than enough bytes to read a size from"
            })
    void anythingElseIsNoPicture(String content) {
        assertThat(ImageHeader.read(content.getBytes(UTF_8))).isEmpty();
    }

    @Test
    void aPictureWithoutASizeIsNone() {
        byte[] png = PictureFiles.read("plain.png");
        Arrays.fill(png, 16, 20, (byte) 0);
        assertThat(ImageHeader.read(png)).isEmpty();

        // The highest bit makes it negative.
        Arrays.fill(png, 16, 20, (byte) 0xff);
        assertThat(ImageHeader.read(png)).isEmpty();
    }

    /** A segment that says it is shorter than its own length field must not be read for ever. */
    @Test
    void aJpegWithAnImpossibleSegmentIsNone() {
        assertThat(ImageHeader.read(bytes(0xff, 0xd8, 0xff, 0xe0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0)))
                .isEmpty();
        assertThat(ImageHeader.read(bytes(0xff, 0xd8, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff)))
                .isEmpty();
    }

    /** Fill bytes may stand before any marker. */
    @Test
    void aJpegWithFillBytesIsRead() {
        assertThat(ImageHeader.read(bytes(0xff, 0xd8, 0xff, 0xff, 0xff, 0xc0, 0, 17, 8, 1, 2, 3, 4, 3)))
                .contains(new ImageHeader(Type.JPEG, 0x304, 0x102));
    }

    /** Some programs leave bytes between two segments. libjpeg goes on to the next marker, and so do browsers. */
    @Test
    void aJpegWithStrayBytesBetweenItsSegmentsIsRead() {
        int[][] strays = {{0}, {1, 2, 3}, {0xff, 0}, {7, 0xff, 0, 0xff, 0xff}, {0xff, 0xd0}, {0xff, 1}};
        for (int[] stray : strays) {
            int[] start = {0xff, 0xd8, 0xff, 0xe0, 0, 4, 9, 9};
            int[] frame = {0xff, 0xc0, 0, 17, 8, 1, 2, 3, 4, 3};
            int[] file =
                    Stream.of(start, stray, frame).flatMapToInt(IntStream::of).toArray();

            assertThat(ImageHeader.read(bytes(file)))
                    .as(Arrays.toString(stray))
                    .contains(new ImageHeader(Type.JPEG, 0x304, 0x102));
        }
    }

    /** Whatever follows, the search comes to an end. */
    @Test
    @Timeout(30)
    void aJpegWithoutAFrameIsNone() {
        Random random = new Random(1);
        for (int filler : new int[] {0, 0xff, 0xd0, 0x41}) {
            byte[] file = new byte[1_000_000];
            Arrays.fill(file, (byte) filler);
            file[0] = (byte) 0xff;
            file[1] = (byte) 0xd8;
            file[2] = (byte) 0xff;
            assertThat(ImageHeader.read(file)).isEmpty();
        }
        for (int i = 0; i < 1000; i++) {
            byte[] file = new byte[2000];
            random.nextBytes(file);
            file[0] = (byte) 0xff;
            file[1] = (byte) 0xd8;
            file[2] = (byte) 0xff;
            assertThatCode(() -> ImageHeader.read(file)).doesNotThrowAnyException();
        }
    }

    /** What follows the end belongs to another picture, such as a preview. */
    @Test
    void aFrameBehindTheEndDoesNotCount() {
        assertThat(ImageHeader.read(bytes(0xff, 0xd8, 0xff, 0xd9, 0xff, 0xc0, 0, 17, 8, 1, 2, 3, 4, 3)))
                .isEmpty();
    }

    @Test
    void theMediaTypeIsTheOneOfTheContent() {
        assertThat(Type.values())
                .extracting(Type::mediaType)
                .containsExactly("image/jpeg", "image/png", "image/gif", "image/webp");
    }

    private static byte[] bytes(int... values) {
        byte[] bytes = new byte[values.length];
        for (int i = 0; i < values.length; i++) {
            bytes[i] = (byte) values[i];
        }
        return bytes;
    }
}
