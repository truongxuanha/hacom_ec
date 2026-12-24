package vn.oks.catalog.adapter.out.query;

import static org.assertj.core.api.Assertions.assertThat;
import static vn.oks.catalog.CatalogTestData.unique;
import static vn.oks.catalog.ContentBuilder.content;
import static vn.oks.catalog.ContentBuilder.full;

import java.util.List;
import java.util.UUID;
import java.util.function.Supplier;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.annotation.Transactional;
import vn.oks.catalog.CatalogStorageTest;
import vn.oks.catalog.CatalogTestData;
import vn.oks.catalog.ContentBuilder;
import vn.oks.catalog.application.ProductCardView;
import vn.oks.catalog.application.ProductPageView;
import vn.oks.catalog.application.port.out.ProductPages;
import vn.oks.catalog.domain.Brand;
import vn.oks.catalog.domain.Category;
import vn.oks.catalog.domain.Product;
import vn.oks.catalog.domain.ProductStatus;

@CatalogStorageTest
@Transactional
class JooqProductPagesTests {

    @Autowired
    private ProductPages pages;

    @Autowired
    private CatalogTestData data;

    private Brand siemens;
    private Brand omron;
    private Category plc;
    private Category pumps;

    @BeforeEach
    void taxonomy() {
        siemens = data.brand("Siemens");
        omron = data.brand("Omron");
        plc = data.category("PLC", null);
        pumps = data.category("Pumps", null);
    }

    @Test
    void anUnknownSlugHasNoPageAndNothingRelated() {
        assertThat(pages.findBySlug(unique("unknown"))).isEmpty();
        assertThat(pages.findRelated(unique("unknown"))).isEmpty();
    }

    @Test
    void aRelatedProductComesAsItsCard() {
        Product product = data.shown(content().primary(plc));
        Product other = data.shown(full(siemens, plc, pumps));

        assertThat(pages.findRelated(slug(product)))
                .containsExactly(ProductCardView.of(ProductPageView.of(other, siemens, List.of(plc))));
    }

    @Test
    void sameBrandComesFirstAndFiveAreEnough() {
        // Stored in turns, so that neither the time nor the id puts them in the wanted order.
        Product product = data.shown(content().primary(plc).brand(siemens));
        Product omron1 = data.shown(content().primary(plc).brand(omron));
        Product siemens1 = data.shown(content().primary(plc).brand(siemens));
        Product unbranded = data.shown(content().primary(plc));
        Product siemens2 = data.shown(content().primary(plc).brand(siemens));
        Product omron2 = data.shown(content().primary(plc).brand(omron));
        data.shown(content().primary(plc));

        List<UUID> related = related(product);

        assertThat(related).hasSize(5);
        assertThat(related.subList(0, 2)).containsExactlyInAnyOrder(id(siemens1), id(siemens2));
        assertThat(related.subList(2, 5)).containsExactlyInAnyOrder(id(omron1), id(omron2), id(unbranded));
        assertThat(related(product)).isEqualTo(related);
    }

    @Test
    void aBrandWithEnoughProductsLeavesNoRoomForOthers() {
        data.shown(content().primary(plc).brand(omron));
        Product product = data.shown(content().primary(plc).brand(siemens));
        List<UUID> sameBrand = shown(6, () -> content().primary(plc).brand(siemens));

        assertThat(related(product)).hasSize(5).isSubsetOf(sameBrand);
    }

    /** What most products of the former site are like. */
    @Test
    void aProductWithoutABrandHasRelatedOnesToo() {
        Product product = data.shown(content().primary(plc));
        List<UUID> unbranded = shown(2, () -> content().primary(plc));
        Product branded = data.shown(content().primary(plc).brand(siemens));

        assertThat(related(product)).containsExactlyInAnyOrder(unbranded.get(0), unbranded.get(1), id(branded));
    }

    @Test
    void onlyPublishedProductsOfThePrimaryCategoryAreRelated() {
        Product product = data.shown(content().primary(plc));
        data.shown(content().primary(plc).status(ProductStatus.DRAFT));
        data.shown(content().primary(pumps).categories(plc.id()));

        assertThat(related(product)).isEmpty();
    }

    @Test
    void aProductWithoutACategoryHasNothingRelated() {
        Product product = data.shown(content().brand(siemens));
        data.shown(content().brand(siemens));

        assertThat(related(product)).isEmpty();
    }

    private List<UUID> shown(int count, Supplier<ContentBuilder> each) {
        return Stream.generate(each)
                .limit(count)
                .map(builder -> id(data.shown(builder)))
                .toList();
    }

    private List<UUID> related(Product product) {
        return pages.findRelated(slug(product)).stream()
                .map(ProductCardView::id)
                .toList();
    }

    private static String slug(Product product) {
        return product.content().slug();
    }

    private static UUID id(Product product) {
        return product.id().value();
    }
}
