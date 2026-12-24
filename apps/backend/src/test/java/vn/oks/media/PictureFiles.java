package vn.oks.media;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.Objects;

/**
 * The pictures in {@code src/test/resources/media}. Those without a word about their size below are 31 x 17.
 * <ul>
 *   <li>{@code sideways-with-position.jpg}: 600 x 400, to be turned by 90 degrees; names a camera maker and a position
 *   <li>{@code transparent.png}: 200 x 100, the left half transparent, the right half red
 *   <li>{@code animated.gif}: 120 x 80, three frames, the first one red
 *   <li>{@code narrow.jpg}: 100 x 60
 * </ul>
 */
public final class PictureFiles {

    private PictureFiles() {}

    public static byte[] read(String name) {
        try (InputStream file =
                Objects.requireNonNull(PictureFiles.class.getResourceAsStream("/media/" + name), name)) {
            return file.readAllBytes();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
