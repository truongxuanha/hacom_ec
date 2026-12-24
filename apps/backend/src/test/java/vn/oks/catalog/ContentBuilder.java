package vn.oks.catalog;

import java.math.BigDecimal;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import vn.oks.catalog.domain.Brand;
import vn.oks.catalog.domain.Category;
import vn.oks.catalog.domain.CategoryId;
import vn.oks.catalog.domain.Document;
import vn.oks.catalog.domain.HttpsUrl;
import vn.oks.catalog.domain.MediaItem;
import vn.oks.catalog.domain.ProductContent;
import vn.oks.catalog.domain.ProductStatus;
import vn.oks.catalog.domain.Specification;
import vn.oks.catalog.domain.Variant;
import vn.oks.catalog.domain.VariantId;
import vn.oks.shared.money.Money;

/** Makes the content of products for tests: a published product with a slug of its own and nothing optional. */
public final class ContentBuilder {

    private String name = "Passbox";
    private String slug = "passbox-" + UUID.randomUUID();
    private ProductStatus status = ProductStatus.PUBLISHED;
    private @Nullable Brand brand;
    private @Nullable CategoryId primaryCategory;
    private Set<CategoryId> categories = Set.of();
    private @Nullable String summary;
    private @Nullable String description;
    private List<Specification> specifications = List.of();
    private List<Variant> variants = List.of(new Variant(VariantId.newId(), null, null, null, true, null));
    private List<MediaItem> media = List.of();
    private List<Document> documents = List.of();
    private @Nullable String seoTitle;
    private @Nullable String seoDescription;

    public static ContentBuilder content() {
        return new ContentBuilder();
    }

    /** Starts from an existing content, to change some of it. */
    public static ContentBuilder like(ProductContent other) {
        ContentBuilder copy = new ContentBuilder();
        copy.name = other.name();
        copy.slug = other.slug();
        copy.status = other.status();
        copy.brand = other.brandId() == null ? null : Brand.create(other.brandId(), null, "Any");
        copy.primaryCategory = other.primaryCategoryId();
        copy.categories = other.categoryIds();
        copy.summary = other.summary();
        copy.description = other.descriptionHtml();
        copy.specifications = other.specifications();
        copy.variants = other.variants();
        copy.media = other.media();
        copy.documents = other.documents();
        copy.seoTitle = other.seoTitle();
        copy.seoDescription = other.seoDescription();
        return copy;
    }

    /** With a value in every field. */
    public static ContentBuilder full(Brand brand, Category primary, Category other) {
        return content()
                .name("PLC S7-200")
                .brand(brand)
                .primary(primary)
                .categories(other.id())
                .summary("Bộ điều khiển\nlập trình")
                .description("<p>Mô tả \"đầy đủ\"</p>")
                .specifications(new Specification("Điện áp", "220 V"), new Specification("Công suất", "750 W"))
                .variants(
                        new Variant(VariantId.newId(), "CPU 224", "6ES7-224", vnd("1250000.50"), true, "v-1"),
                        new Variant(VariantId.newId(), "CPU 226", "6ES7-226", vnd("987654321"), false, "v-2"))
                .media(
                        new MediaItem(new HttpsUrl("https://cdn.oks.vn/front.jpg"), "Mặt trước", 800, 600),
                        new MediaItem(new HttpsUrl("https://cdn.oks.vn/back.jpg"), null, null, null))
                .documents(new Document("Catalogue", new HttpsUrl("https://cdn.oks.vn/s7.pdf")))
                .seo("PLC S7-200 chính hãng", "Mua PLC S7-200");
    }

    public ContentBuilder name(String value) {
        name = value;
        return this;
    }

    public ContentBuilder slug(String value) {
        slug = value;
        return this;
    }

    public ContentBuilder status(ProductStatus value) {
        status = value;
        return this;
    }

    public ContentBuilder brand(@Nullable Brand value) {
        brand = value;
        return this;
    }

    public ContentBuilder primary(@Nullable Category value) {
        primaryCategory = value == null ? null : value.id();
        return this;
    }

    public ContentBuilder categories(CategoryId... values) {
        categories = Set.of(values);
        return this;
    }

    public ContentBuilder summary(@Nullable String value) {
        summary = value;
        return this;
    }

    public ContentBuilder description(@Nullable String value) {
        description = value;
        return this;
    }

    public ContentBuilder specifications(Specification... values) {
        specifications = List.of(values);
        return this;
    }

    public ContentBuilder variants(Variant... values) {
        variants = List.of(values);
        return this;
    }

    public ContentBuilder media(MediaItem... values) {
        media = List.of(values);
        return this;
    }

    public ContentBuilder documents(Document... values) {
        documents = List.of(values);
        return this;
    }

    public ContentBuilder seo(@Nullable String title, @Nullable String text) {
        seoTitle = title;
        seoDescription = text;
        return this;
    }

    public ProductContent build() {
        return new ProductContent(
                name,
                slug,
                status,
                brand == null ? null : brand.id(),
                primaryCategory,
                categories,
                summary,
                description,
                specifications,
                variants,
                media,
                documents,
                seoTitle,
                seoDescription);
    }

    public static Money vnd(String amount) {
        return new Money(new BigDecimal(amount), "VND");
    }
}
