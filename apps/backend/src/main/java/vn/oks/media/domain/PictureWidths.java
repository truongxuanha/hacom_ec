package vn.oks.media.domain;

import java.util.List;
import java.util.stream.IntStream;

/** The widths a picture is kept in. */
public final class PictureWidths {

    /** No file is wider, however wide the original is. */
    public static final int WIDEST = 1280;

    private static final int[] STEPS = {160, 320, 480, 640, 960, WIDEST};

    private PictureWidths() {}

    /**
     * Never wider than the original, which has nothing more to show. One between two steps is kept in its own width too.
     *
     * @return narrowest first
     */
    public static List<Integer> of(int original) {
        if (original < 1) {
            throw new IllegalArgumentException("Not the width of a picture: " + original);
        }
        IntStream smaller = IntStream.of(STEPS).filter(step -> step < original);
        return IntStream.concat(smaller, IntStream.of(Math.min(original, WIDEST)))
                .distinct()
                .boxed()
                .toList();
    }
}
