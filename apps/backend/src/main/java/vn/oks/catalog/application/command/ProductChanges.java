package vn.oks.catalog.application.command;

import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.jspecify.annotations.Nullable;
import vn.oks.catalog.domain.ProductContent;
import vn.oks.catalog.domain.Variant;

/** What an edit did, for the audit trail: each member that is different, before and after. */
final class ProductChanges {

    private ProductChanges() {}

    static Map<String, @Nullable Object> between(ProductContent before, ProductContent after) {
        Map<String, @Nullable Object> old = members(before);
        Map<String, @Nullable Object> changes = new LinkedHashMap<>();
        members(after).forEach((member, value) -> {
            if (!Objects.equals(old.get(member), value)) {
                Map<String, @Nullable Object> change = new LinkedHashMap<>();
                change.put("before", old.get(member));
                change.put("after", value);
                changes.put(member, change);
            }
        });
        return changes;
    }

    /** With plain values, in the names and forms the admin API has. */
    private static Map<String, @Nullable Object> members(ProductContent content) {
        Map<String, @Nullable Object> members = new LinkedHashMap<>();
        members.put("name", content.name());
        members.put("slug", content.slug());
        members.put("status", content.status().name());
        members.put(
                "brandId",
                content.brandId() == null ? null : content.brandId().value().toString());
        members.put(
                "primaryCategoryId",
                content.primaryCategoryId() == null
                        ? null
                        : content.primaryCategoryId().value().toString());
        members.put(
                "categoryIds",
                content.categoryIds().stream()
                        .map(category -> category.value().toString())
                        .sorted()
                        .toList());
        members.put("summary", content.summary());
        members.put("descriptionHtml", content.descriptionHtml());
        members.put("specifications", content.specifications());
        members.put(
                "variants",
                content.variants().stream().map(ProductChanges::members).toList());
        members.put(
                "media",
                content.media().stream()
                        .map(item -> members(
                                "url", item.url().value(),
                                "alt", item.alt(),
                                "width", item.width(),
                                "height", item.height()))
                        .toList());
        members.put(
                "documents",
                content.documents().stream()
                        .map(document -> members(
                                "name", document.name(), "url", document.url().value()))
                        .toList());
        members.put("seoTitle", content.seoTitle());
        members.put("seoDescription", content.seoDescription());
        return members;
    }

    private static Map<String, @Nullable Object> members(Variant variant) {
        return members(
                "id", variant.id().value().toString(),
                "name", variant.name(),
                "sku", variant.sku(),
                "price", variant.price(),
                "priceVisible", variant.priceVisible());
    }

    /** {@code Map.of} refuses the values that are null. */
    private static Map<String, @Nullable Object> members(@Nullable Object... namesAndValues) {
        Map<String, @Nullable Object> members = new LinkedHashMap<>();
        List<@Nullable Object> all = Arrays.asList(namesAndValues);
        for (int i = 0; i < all.size(); i += 2) {
            members.put(String.valueOf(all.get(i)), all.get(i + 1));
        }
        return members;
    }
}
