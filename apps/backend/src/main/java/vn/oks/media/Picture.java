package vn.oks.media;

import java.util.List;

/**
 * A picture as a page shows it.
 *
 * @param variants AVIF, narrowest first; width and height are those of the widest
 * @param fallbackUrl a JPEG, for whoever cannot read AVIF
 */
public record Picture(int width, int height, List<Variant> variants, String fallbackUrl) {

    public Picture {
        variants = List.copyOf(variants);
    }

    public record Variant(int width, String url) {}
}
