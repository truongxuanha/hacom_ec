package vn.oks.catalog.adapter.out.query;

import static org.assertj.core.api.Assertions.assertThat;
import static vn.oks.catalog.CatalogTestData.unique;
import static vn.oks.catalog.ContentBuilder.content;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Random;
import java.util.UUID;
import java.util.function.BiFunction;
import java.util.stream.Stream;
import org.jooq.DSLContext;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.annotation.Transactional;
import vn.oks.catalog.CatalogStorageTest;
import vn.oks.catalog.CatalogTestData;
import vn.oks.catalog.StatementCounter;
import vn.oks.catalog.application.ProductCardView;
import vn.oks.catalog.application.ProductOrder;
import vn.oks.catalog.application.port.out.ProductLists;
import vn.oks.catalog.domain.Category;
import vn.oks.shared.paging.Page;
import vn.oks.shared.paging.PageRequest;

@CatalogStorageTest
@Transactional
class JooqProductListsTests {

    @Autowired
    private ProductLists lists;

    @Autowired
    private CatalogTestData data;

    @Autowired
    private DSLContext dsl;

    @Autowired
    private StatementCounter statements;

    private Category plc;

    @BeforeEach
    void onlyWhatTheTestMakes() {
        // The database is shared; this transaction does not see what others have left there.
        dsl.execute("delete from catalog.product_page_view");
        plc = data.category("PLC", null);
    }

    /** Thirty of the same name are more than a page, so a page has to break among them. */
    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void everyProductIsOnOnePageInEveryOrder(boolean ofCategory) {
        List<String> names = new ArrayList<>(Collections.nCopies(30, "Cảm biến"));
        // They differ in accents and capitals only, and each is there three times.
        List<String> alike =
                List.of("cam bien", "Cam bien", "cảm biến", "CẢM BIẾN", "Cám biên", "Cẩm biên", "Cạm bien", "Cam biển");
        for (int i = 0; i < 3; i++) {
            names.addAll(alike);
        }
        names.addAll(List.of("Ampe", "Zen", "Đèn", "Dao", "Ổ cắm", "Ong"));
        // Mixed the same way every time: the order they are made in must not be the wanted one.
        Collections.shuffle(names, new Random(7));
        List<UUID> made = names.stream()
                .map(name -> data.shown(content().primary(plc).name(name)).id().value())
                .toList();
        BiFunction<ProductOrder, PageRequest, Page<ProductCardView>> list = ofCategory
                ? (order, page) -> lists.findInCategory(slug(plc), order, page).orElseThrow()
                : lists::findAll;

        List<ProductCardView> newest = allPages(list, ProductOrder.NEWEST);
        List<ProductCardView> ascending = allPages(list, ProductOrder.NAME_ASC);
        List<ProductCardView> descending = allPages(list, ProductOrder.NAME_DESC);

        assertThat(made).hasSize(60);
        assertThat(ids(newest)).isEqualTo(made.reversed());
        assertThat(ids(ascending)).containsExactlyInAnyOrderElementsOf(made);
        assertThat(ids(descending)).isEqualTo(ids(ascending).reversed());
        // Those of one name are together, the oldest first.
        List<String> inOrder =
                ascending.stream().map(ProductCardView::name).distinct().toList();
        assertThat(ascending)
                .isSortedAccordingTo(Comparator.comparingInt((ProductCardView card) -> inOrder.indexOf(card.name()))
                        .thenComparing(card -> card.id().toString()));
        assertThat(inOrder).startsWith("Ampe").endsWith("Dao", "Đèn", "Ong", "Ổ cắm", "Zen");
    }

    @Test
    void namesAreSortedByTheRulesForVietnamese() {
        List<String> sorted = List.of("Ampe", "Áo", "Ắc quy", "Dao", "Đèn", "Ong", "Ổ cắm");
        sorted.reversed().forEach(name -> data.shown(content().primary(plc).name(name)));
        PageRequest first = new PageRequest(1, 24);

        assertThat(lists.findAll(ProductOrder.NAME_ASC, first).items())
                .extracting(ProductCardView::name)
                .isEqualTo(sorted);
        assertThat(lists.findInCategory(slug(plc), ProductOrder.NAME_ASC, first)
                        .orElseThrow()
                        .items())
                .extracting(ProductCardView::name)
                .isEqualTo(sorted);
    }

    @Test
    void aPagePastTheLastOneIsEmptyAndStillKnowsTheTotal() {
        data.shown(content().primary(plc));

        Page<ProductCardView> beyond = lists.findAll(ProductOrder.NEWEST, new PageRequest(9999, 24));

        assertThat(beyond).isEqualTo(new Page<ProductCardView>(List.of(), 9999, 24, 1));
        assertThat(lists.findInCategory(slug(plc), ProductOrder.NEWEST, new PageRequest(2, 24)))
                .contains(new Page<>(List.of(), 2, 24, 1));
    }

    @Test
    void anUnknownCategoryIsToldFromAnEmptyOne() {
        PageRequest first = new PageRequest(1, 24);

        assertThat(lists.findInCategory(unique("unknown"), ProductOrder.NEWEST, first))
                .isEmpty();
        assertThat(lists.findInCategory(slug(plc), ProductOrder.NEWEST, first))
                .contains(new Page<>(List.of(), 1, 24, 0));
    }

    /** Read committed gives each statement its own moment: in two, a product could be counted and not be there. */
    @Test
    void theTotalAndTheProductsAreReadInOneStatement() {
        data.shown(content().primary(plc));
        PageRequest first = new PageRequest(1, 24);

        assertThat(statements.during(() -> lists.findAll(ProductOrder.NEWEST, first)))
                .isOne();
        // The other one finds the category.
        assertThat(statements.during(() -> lists.findInCategory(slug(plc), ProductOrder.NEWEST, first)))
                .isEqualTo(2);
    }

    private static List<ProductCardView> allPages(
            BiFunction<ProductOrder, PageRequest, Page<ProductCardView>> list, ProductOrder order) {
        return Stream.of(1, 2, 3)
                .map(number -> list.apply(order, new PageRequest(number, 24)))
                .peek(page -> assertThat(page.totalItems()).isEqualTo(60))
                .flatMap(page -> page.items().stream())
                .toList();
    }

    private static List<UUID> ids(List<ProductCardView> cards) {
        return cards.stream().map(ProductCardView::id).toList();
    }

    private static String slug(Category category) {
        return category.content().slug();
    }
}
