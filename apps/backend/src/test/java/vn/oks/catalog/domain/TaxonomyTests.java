package vn.oks.catalog.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;
import vn.oks.shared.error.DomainException;

/** Brands and categories. */
class TaxonomyTests {

    @Test
    void aBrandIsRenamedOnlyToAnotherName() {
        Brand brand = Brand.create(BrandId.newId(), "1", " Siemens ");

        assertThat(brand.name()).isEqualTo("Siemens");
        assertThat(brand.rename("Siemens ")).isFalse();
        assertThat(brand.rename("SIEMENS")).isTrue();
        assertThat(brand.name()).isEqualTo("SIEMENS");
    }

    @Test
    void aBrandHasAName() {
        Brand brand = Brand.restore(BrandId.newId(), null, "Siemens", 3);

        assertRefused(CatalogErrorCode.INVALID_BRAND, () -> Brand.create(BrandId.newId(), null, " "));
        assertRefused(CatalogErrorCode.INVALID_BRAND, () -> brand.rename(""));
        assertThat(brand.name()).isEqualTo("Siemens");
        assertThat(brand.version()).isEqualTo(3);
    }

    @Test
    void aCategoryIsEditedOnlyWhenSomethingChanges() {
        CategoryId parent = CategoryId.newId();
        Category category = Category.create(CategoryId.newId(), "7", new Category.Content("PLC", "plc", parent, 1));

        assertThat(category.edit(new Category.Content(" PLC ", "plc", parent, 1)))
                .isFalse();
        assertThat(category.edit(new Category.Content("PLC", "plc", null, 1))).isTrue();
        assertThat(category.content().parentId()).isNull();
    }

    @Test
    void aCategoryIsNotInsideItself() {
        CategoryId id = CategoryId.newId();
        Category.Content inItself = new Category.Content("PLC", "plc", id, 0);
        Category category = Category.create(id, null, new Category.Content("PLC", "plc", null, 0));

        assertRefused(CatalogErrorCode.INVALID_CATEGORY, () -> Category.create(id, null, inItself));
        assertRefused(CatalogErrorCode.INVALID_CATEGORY, () -> category.edit(inItself));
        assertThat(category.content().parentId()).isNull();
    }

    @Test
    void aCategoryHasAName() {
        assertRefused(CatalogErrorCode.INVALID_CATEGORY, () -> new Category.Content(" ", "plc", null, 0));
    }

    private static void assertRefused(CatalogErrorCode code, Runnable call) {
        assertThatThrownBy(call::run)
                .isInstanceOfSatisfying(
                        DomainException.class,
                        refused -> assertThat(refused.errorCode()).isEqualTo(code));
    }
}
