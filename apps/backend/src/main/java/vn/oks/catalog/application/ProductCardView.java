package vn.oks.catalog.application;

import java.util.UUID;
import org.jspecify.annotations.Nullable;
import vn.oks.catalog.application.ProductPageView.ImageView;
import vn.oks.catalog.application.ProductPageView.VariantView;
import vn.oks.shared.money.Money;

/**
 * A product in a list. A card stands for the first variant: that is the one it puts into the basket.
 *
 * @param image the first picture, or null when there is none
 * @param price null when it is on request
 */
public record ProductCardView(
        UUID id,
        String slug,
        String name,
        @Nullable String brandName,
        UUID variantId,
        @Nullable String sku,
        @Nullable Money price,
        @Nullable ImageView image) {

    /** Made from the page, so that it cannot show what the page does not. */
    public static ProductCardView of(ProductPageView page) {
        VariantView variant = page.variants().getFirst();
        return new ProductCardView(
                page.id(),
                page.slug(),
                page.name(),
                page.brand() == null ? null : page.brand().name(),
                variant.id(),
                variant.sku(),
                variant.price(),
                page.media().isEmpty() ? null : page.media().getFirst());
    }
}
