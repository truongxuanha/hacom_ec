package vn.oks.catalog.application;

import static org.assertj.core.api.Assertions.assertThat;
import static vn.oks.catalog.ContentBuilder.content;
import static vn.oks.catalog.ContentBuilder.full;
import static vn.oks.catalog.ContentBuilder.vnd;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import vn.oks.catalog.application.ProductPageView.BrandView;
import vn.oks.catalog.application.ProductPageView.CategoryView;
import vn.oks.catalog.application.ProductPageView.DocumentView;
import vn.oks.catalog.application.ProductPageView.ImageVariantView;
import vn.oks.catalog.application.ProductPageView.ImageView;
import vn.oks.catalog.application.ProductPageView.SpecificationView;
import vn.oks.catalog.application.ProductPageView.VariantView;
import vn.oks.catalog.domain.Brand;
import vn.oks.catalog.domain.BrandId;
import vn.oks.catalog.domain.Category;
import vn.oks.catalog.domain.CategoryId;
import vn.oks.catalog.domain.Product;
import vn.oks.catalog.domain.ProductId;
import vn.oks.media.Picture;
import vn.oks.media.Picture.Variant;

class ProductViewsTests {

    private static final Brand BRAND = Brand.create(BrandId.newId(), null, "Siemens");
    private static final Category AUTOMATION = category("Tự động hóa", "tu-dong-hoa");
    private static final Category PLC = category("PLC", "plc");

    @Test
    void thePageHasEverythingThePublicMaySee() {
        Product product = Product.create(
                ProductId.newId(),
                "s-1",
                full(BRAND, PLC, AUTOMATION).slug("s7-200").build());
        var variants = product.content().variants();
        ImageView front = new ImageView("https://cdn.oks.vn/front.jpg", "Mặt trước", 800, 600, List.of(), null);

        ProductPageView page =
                ProductPageView.of(product, BRAND, List.of(AUTOMATION, PLC), "<p>Mô tả của trang</p>", Map.of());

        assertThat(page)
                .isEqualTo(new ProductPageView(
                        product.id().value(),
                        "s7-200",
                        "PLC S7-200",
                        new BrandView(BRAND.id().value(), "Siemens"),
                        PLC.id().value(),
                        List.of(
                                new CategoryView(AUTOMATION.id().value(), "Tự động hóa", "tu-dong-hoa"),
                                new CategoryView(PLC.id().value(), "PLC", "plc")),
                        "Bộ điều khiển\nlập trình",
                        "<p>Mô tả của trang</p>",
                        List.of(new SpecificationView("Điện áp", "220 V"), new SpecificationView("Công suất", "750 W")),
                        List.of(
                                new VariantView(variants.get(0).id().value(), "CPU 224", "6ES7-224", vnd("1250000.50")),
                                // Its price is hidden.
                                new VariantView(variants.get(1).id().value(), "CPU 226", "6ES7-226", null)),
                        List.of(front, new ImageView("https://cdn.oks.vn/back.jpg", null, null, null, List.of(), null)),
                        List.of(new DocumentView("Catalogue", "https://cdn.oks.vn/s7.pdf")),
                        "PLC S7-200 chính hãng",
                        "Mua PLC S7-200"));
        assertThat(ProductCardView.of(page))
                .isEqualTo(new ProductCardView(
                        product.id().value(),
                        "s7-200",
                        "PLC S7-200",
                        "Siemens",
                        variants.get(0).id().value(),
                        "6ES7-224",
                        vnd("1250000.50"),
                        front));
    }

    @Test
    void whatIsMissingIsNullOrEmpty() {
        Product product = Product.create(ProductId.newId(), null, content().build());

        ProductPageView page = ProductPageView.of(product, null, List.of(), null, Map.of());

        assertThat(page.brand()).isNull();
        assertThat(page.primaryCategoryId()).isNull();
        assertThat(page.breadcrumb()).isEmpty();
        ProductCardView card = ProductCardView.of(page);
        assertThat(card.brandName()).isNull();
        assertThat(card.price()).isNull();
        assertThat(card.image()).isNull();
    }

    /** Its own size counts and not the one somebody has written down for the source. */
    @Test
    void aPictureThatIsReadyComesWithItsSizesOnThePageAndTheCard() {
        Product product = Product.create(
                ProductId.newId(), "s-1", full(BRAND, PLC, AUTOMATION).build());
        Picture ready = new Picture(
                300,
                200,
                List.of(
                        new Variant(160, "https://pictures.example/160.avif"),
                        new Variant(300, "https://pictures.example/300.avif")),
                "https://pictures.example/300.jpg");

        ProductPageView page =
                ProductPageView.of(product, BRAND, List.of(PLC), null, Map.of("https://cdn.oks.vn/front.jpg", ready));

        ImageView front = new ImageView(
                "https://cdn.oks.vn/front.jpg",
                "Mặt trước",
                300,
                200,
                List.of(
                        new ImageVariantView(160, "https://pictures.example/160.avif"),
                        new ImageVariantView(300, "https://pictures.example/300.avif")),
                "https://pictures.example/300.jpg");
        assertThat(page.media())
                .containsExactly(
                        front, new ImageView("https://cdn.oks.vn/back.jpg", null, null, null, List.of(), null));
        assertThat(ProductCardView.of(page).image()).isEqualTo(front);
    }

    private static Category category(String name, String slug) {
        return Category.create(CategoryId.newId(), null, new Category.Content(name, slug, null, 0, null, null));
    }
}
