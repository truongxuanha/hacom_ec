package vn.oks.catalog.domain;

import org.jmolecules.ddd.annotation.ValueObject;
import org.jspecify.annotations.Nullable;
import vn.oks.shared.error.DomainException;
import vn.oks.shared.text.Texts;

/**
 * A picture of the product.
 *
 * @param alt what it shows, for those who cannot see it; null when nobody has described it
 * @param width in pixels; null, like the height, when the size is not known
 */
@ValueObject
public record MediaItem(
        HttpsUrl url,
        @Nullable String alt,
        @Nullable Integer width,
        @Nullable Integer height) {

    public MediaItem {
        alt = Texts.line(alt, "The description of a picture", 300, CatalogErrorCode.INVALID_PRODUCT);
        if ((width == null) != (height == null) || isNotPositive(width) || isNotPositive(height)) {
            throw new DomainException(
                    CatalogErrorCode.INVALID_PRODUCT, "A picture has a positive width and height, or neither.");
        }
    }

    private static boolean isNotPositive(@Nullable Integer pixels) {
        return pixels != null && pixels <= 0;
    }
}
