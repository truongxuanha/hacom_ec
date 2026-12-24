package vn.oks.media.domain;

import java.util.List;
import org.jmolecules.ddd.annotation.ValueObject;

/**
 * A picture in our storage.
 *
 * @param width of the widest AVIF file, in pixels, the right way up; so is the height. That is the original's, up to 1280
 * @param widths of the AVIF files, narrowest first
 * @param fallbackWidth of the one JPEG file
 */
@ValueObject
public record Asset(ContentHash hash, int width, int height, List<Integer> widths, int fallbackWidth) {

    public Asset {
        widths = List.copyOf(widths);
        if (width < 1 || height < 1 || fallbackWidth < 1 || widths.isEmpty() || !isAscending(widths)) {
            throw new IllegalArgumentException("A picture has a size, and files of different widths, narrowest first");
        }
    }

    private static boolean isAscending(List<Integer> widths) {
        int previous = 0;
        for (int width : widths) {
            if (width <= previous) {
                return false;
            }
            previous = width;
        }
        return true;
    }
}
