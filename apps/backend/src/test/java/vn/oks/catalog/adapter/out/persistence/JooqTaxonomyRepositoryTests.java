package vn.oks.catalog.adapter.out.persistence;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static vn.oks.catalog.CatalogTestData.unique;

import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.transaction.TestTransaction;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.annotation.Transactional;
import vn.oks.catalog.CatalogStorageTest;
import vn.oks.catalog.CatalogTestData;
import vn.oks.catalog.application.port.out.TaxonomyRepository;
import vn.oks.catalog.domain.Brand;
import vn.oks.catalog.domain.BrandId;
import vn.oks.catalog.domain.CatalogErrorCode;
import vn.oks.catalog.domain.Category;
import vn.oks.catalog.domain.Category.Content;
import vn.oks.catalog.domain.CategoryId;
import vn.oks.shared.error.DomainException;
import vn.oks.shared.error.ErrorCode;
import vn.oks.shared.error.PlatformErrorCode;

@CatalogStorageTest
@Transactional
class JooqTaxonomyRepositoryTests {

    @Autowired
    private TaxonomyRepository taxonomy;

    @Autowired
    private CatalogTestData data;

    private Category top;
    private Category middle;
    private Category bottom;

    @BeforeEach
    void tree() {
        top = data.category("Top", null);
        middle = data.category("Middle", top);
        bottom = data.category("Bottom", middle);
    }

    @Test
    void readsBackABrand() {
        String sourceId = unique("source");
        Brand brand = Brand.create(BrandId.newId(), sourceId, "Siemens");

        taxonomy.insert(brand);

        assertThat(taxonomy.findBrand(brand.id()))
                .get()
                .usingRecursiveComparison()
                .isEqualTo(brand);
        assertThat(taxonomy.findBrandsBySourceIds(List.of(sourceId, unique("other"))))
                .singleElement()
                .usingRecursiveComparison()
                .isEqualTo(brand);
        assertThat(taxonomy.findBrand(BrandId.newId())).isEmpty();
    }

    @Test
    void readsBackACategory() {
        String sourceId = unique("source");
        Category category = Category.create(
                CategoryId.newId(), sourceId, new Content("PLC", unique("plc"), top.id(), 3, "Title", "Text"));

        taxonomy.insert(category);

        assertThat(taxonomy.findCategories(List.of(category.id(), CategoryId.newId())))
                .singleElement()
                .usingRecursiveComparison()
                .isEqualTo(category);
        assertThat(taxonomy.findCategoriesBySourceIds(List.of(sourceId, unique("other"))))
                .singleElement()
                .usingRecursiveComparison()
                .isEqualTo(category);
    }

    @Test
    void knowsTheCurrentSlugOfEveryCategory() {
        String former = bottom.content().slug();
        String slug = unique("renamed");
        data.change(bottom, new Content("Bottom", slug, middle.id(), 0, null, null));

        assertThat(taxonomy.findCategorySlugs())
                .contains(top.content().slug(), middle.content().slug(), slug)
                .doesNotContain(former);
    }

    @Test
    void updateStoresTheChangesAndRaisesTheVersion() {
        Brand brand = data.brand("Simens");
        Content moved = new Content("Renamed", unique("renamed"), null, 9, "New title", "New text");

        data.rename(brand, "Siemens");
        data.change(bottom, moved);

        assertThat(data.storedBrand(brand).name()).isEqualTo("Siemens");
        assertThat(data.storedBrand(brand).version()).isEqualTo(1);
        assertThat(data.storedCategory(bottom).content()).isEqualTo(moved);
        assertThat(data.storedCategory(bottom).version()).isEqualTo(1);
        assertThat(data.storedCategory(middle).content()).isEqualTo(middle.content());
    }

    @Test
    void aStaleUpdateIsRefused() {
        Brand brand = data.brand("Siemens");
        data.rename(brand, "First");
        brand.rename("Second");
        data.change(top, new Content("First", top.content().slug(), null, 0, null, null));
        top.edit(new Content("Second", top.content().slug(), null, 0, null, null));

        assertRefused(PlatformErrorCode.PRECONDITION_FAILED, () -> taxonomy.update(brand));
        assertRefused(PlatformErrorCode.PRECONDITION_FAILED, () -> taxonomy.update(top));

        assertThat(data.storedBrand(brand).name()).isEqualTo("First");
        assertThat(data.storedCategory(top).content().name()).isEqualTo("First");
    }

    /** The domain sees only a category that is its own parent. */
    @Test
    void aCategoryCannotMoveIntoOneOfItsDescendants() {
        Content insideBottom = new Content("Top", top.content().slug(), bottom.id(), 0, null, null);

        assertRefused(CatalogErrorCode.INVALID_CATEGORY, () -> data.change(top, insideBottom));

        assertThat(data.storedCategory(top).content().parentId()).isNull();
    }

    @Test
    void writesNeedTheCallersTransaction() {
        TestTransaction.end();
        Brand brand = Brand.create(BrandId.newId(), null, "Siemens");

        for (Runnable write : List.<Runnable>of(
                () -> taxonomy.insert(brand),
                () -> taxonomy.update(brand),
                () -> taxonomy.insert(top),
                () -> taxonomy.update(top))) {
            assertThatThrownBy(write::run).isInstanceOf(IllegalTransactionStateException.class);
        }
    }

    private static void assertRefused(ErrorCode code, Runnable update) {
        assertThatThrownBy(update::run)
                .isInstanceOfSatisfying(
                        DomainException.class,
                        refused -> assertThat(refused.errorCode()).isEqualTo(code));
    }
}
