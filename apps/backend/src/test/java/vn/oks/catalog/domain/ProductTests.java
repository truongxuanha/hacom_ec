package vn.oks.catalog.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import vn.oks.shared.error.DomainException;
import vn.oks.shared.money.Money;

class ProductTests {

    private static final Specification VOLTAGE = new Specification("Điện áp", "220 V");
    private static final Specification POWER = new Specification("Công suất", "750 W");
    private static final Variant VARIANT = new Variant(VariantId.newId(), null, "S7-200", null, true, null);

    /** Most products of the former site look like this. */
    @Test
    void needsNoMoreThanANameASlugAndAVariant() {
        ProductContent content = content(" Passbox ", List.of(VARIANT), List.of(), null, Set.of(), " ");

        assertThat(content.name()).isEqualTo("Passbox");
        assertThat(content.summary()).isNull();
        assertThat(content.brandId()).isNull();
        assertThat(content.categoryIds()).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "  ", "Pass\nbox", "Pass\0box"})
    void rejectsWhatIsNoName(String name) {
        assertInvalid(() -> content(name, List.of(VARIANT), List.of(), null, Set.of(), null));
    }

    @Test
    void aNameHasALengthLimit() {
        assertThat(named("a".repeat(300)).name()).hasSize(300);
        assertInvalid(() -> named("a".repeat(301)));
    }

    /** PostgreSQL cannot store it, and the request would end in an internal error. */
    @Test
    void rejectsANulCharacterInLongTexts() {
        assertInvalid(() -> content("Passbox", List.of(VARIANT), List.of(), null, Set.of(), "a\0b"));
    }

    @Test
    void longTextsKeepTheirLines() {
        assertThat(content("Passbox", List.of(VARIANT), List.of(), null, Set.of(), "a\nb")
                        .summary())
                .isEqualTo("a\nb");
    }

    @Test
    void hasAtLeastOneVariant() {
        assertInvalid(() -> content("Passbox", List.of(), List.of(), null, Set.of(), null));
    }

    @Test
    void itsVariantsHaveDifferentIds() {
        Variant sameId = new Variant(VARIANT.id(), "Other", null, null, true, null);

        assertInvalid(() -> content("Passbox", List.of(VARIANT, sameId), List.of(), null, Set.of(), null));
    }

    @Test
    void thePrimaryCategoryIsOneOfItsCategories() {
        CategoryId primary = CategoryId.newId();
        CategoryId other = CategoryId.newId();

        ProductContent content = content("Passbox", List.of(VARIANT), List.of(), primary, Set.of(other), null);

        assertThat(content.categoryIds()).containsExactlyInAnyOrder(primary, other);
    }

    @Test
    void doesNotChangeWithTheListsItWasMadeFrom() {
        List<Specification> specifications = new ArrayList<>(List.of(VOLTAGE));
        ProductContent content = content("Passbox", List.of(VARIANT), specifications, null, Set.of(), null);

        specifications.add(POWER);

        assertThat(content.specifications()).containsExactly(VOLTAGE);
    }

    @Test
    void editReplacesTheContent() {
        Product product = Product.create(ProductId.newId(), "5658865", named("Passbox"));

        assertThat(product.edit(named("Passbox inox"))).isTrue();

        assertThat(product.content().name()).isEqualTo("Passbox inox");
        assertThat(product.sourceId()).isEqualTo("5658865");
    }

    /** What an import that runs again relies on: nothing stored, no page refreshed. */
    @Test
    void editWithTheSameContentIsNoChange() {
        VariantId variant = VariantId.newId();
        CategoryId first = CategoryId.newId();
        CategoryId second = CategoryId.newId();
        Product product = Product.create(ProductId.newId(), null, full(variant, first, second, "1250000"));

        // The same values in objects of their own: other scale, spaces, and order of the categories.
        assertThat(product.edit(full(variant, second, first, "1250000.00"))).isFalse();
    }

    @Test
    void theOrderOfSpecificationsMatters() {
        Product product = Product.create(
                ProductId.newId(),
                null,
                content("Passbox", List.of(VARIANT), List.of(VOLTAGE, POWER), null, Set.of(), null));

        assertThat(product.edit(content("Passbox", List.of(VARIANT), List.of(POWER, VOLTAGE), null, Set.of(), null)))
                .isTrue();
        assertThat(product.content().specifications()).containsExactly(POWER, VOLTAGE);
    }

    @Test
    void onlyAPublishedProductIsPublic() {
        Product product = Product.create(ProductId.newId(), null, named("Passbox"));

        assertThat(product.published()).isFalse();
        product.edit(full(VariantId.newId(), CategoryId.newId(), CategoryId.newId(), "1"));
        assertThat(product.published()).isTrue();
    }

    @Test
    void isRestoredAsItWasStored() {
        ProductId id = new ProductId(UUID.randomUUID());

        Product stored = Product.restore(id, "42", named("Passbox"), 7);

        assertThat(stored.id()).isEqualTo(id);
        assertThat(stored.sourceId()).isEqualTo("42");
        assertThat(stored.content()).isEqualTo(named("Passbox"));
        assertThat(stored.version()).isEqualTo(7);
        assertThat(stored).hasToString("Product[id=" + id.value() + "]");
    }

    private static ProductContent named(String name) {
        return content(name, List.of(VARIANT), List.of(), null, Set.of(), null);
    }

    private static ProductContent content(
            String name,
            List<Variant> variants,
            List<Specification> specifications,
            @Nullable CategoryId primary,
            Set<CategoryId> categories,
            @Nullable String summary) {
        return new ProductContent(
                name,
                "passbox",
                ProductStatus.DRAFT,
                null,
                primary,
                categories,
                summary,
                null,
                specifications,
                variants,
                List.of(),
                List.of(),
                null,
                null);
    }

    private static ProductContent full(VariantId variant, CategoryId one, CategoryId other, String price) {
        HttpsUrl url = new HttpsUrl("https://cdn.oks.vn/a");
        CategoryId primary = one.value().compareTo(other.value()) < 0 ? one : other;
        return new ProductContent(
                " PLC S7-200 ",
                "plc-s7-200",
                ProductStatus.PUBLISHED,
                null,
                primary,
                new LinkedHashSet<>(List.of(one, other)),
                "Summary",
                "<p>Text</p>",
                List.of(new Specification("Điện áp", "220 V")),
                List.of(new Variant(variant, null, "S7-200", new Money(new BigDecimal(price), "VND"), true, "9")),
                List.of(new MediaItem(url, "PLC", 800, 600)),
                List.of(new Document("Catalogue", url)),
                "Title",
                "Description");
    }

    private static void assertInvalid(ThrowingCallable call) {
        assertThatThrownBy(call)
                .isInstanceOfSatisfying(
                        DomainException.class,
                        refused -> assertThat(refused.errorCode()).isEqualTo(CatalogErrorCode.INVALID_PRODUCT));
    }
}
