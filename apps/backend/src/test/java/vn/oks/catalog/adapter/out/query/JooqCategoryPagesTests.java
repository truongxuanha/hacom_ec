package vn.oks.catalog.adapter.out.query;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.annotation.Transactional;
import vn.oks.catalog.CatalogStorageTest;
import vn.oks.catalog.CatalogTestData;
import vn.oks.catalog.StatementCounter;
import vn.oks.catalog.application.CategoryPageView;
import vn.oks.catalog.application.port.out.CategoryPages;
import vn.oks.catalog.domain.Category;

/** What the answers look like is for {@code CategoryApiTests}; here is how much work they are. */
@CatalogStorageTest
@Transactional
class JooqCategoryPagesTests {

    @Autowired
    private CategoryPages pages;

    @Autowired
    private CatalogTestData data;

    @Autowired
    private StatementCounter statements;

    @Test
    void theNumberOfQueriesDoesNotGrowWithTheTree() {
        Category alone = data.category("Alone", null);
        Category deep = data.category("Top", null);
        for (int i = 0; i < 8; i++) {
            deep = data.category("Level " + i, deep);
        }
        for (int i = 0; i < 20; i++) {
            data.category("Child " + i, deep);
            data.category("Top " + i, null);
        }
        String slug = deep.content().slug();

        CategoryPageView page = pages.findBySlug(slug).orElseThrow();
        assertThat(page.breadcrumb()).hasSize(8);
        assertThat(page.children()).hasSize(20);

        assertThat(statements.during(() -> pages.findBySlug(slug)))
                .isEqualTo(
                        statements.during(() -> pages.findBySlug(alone.content().slug())))
                .isEqualTo(3);
        assertThat(statements.during(() -> pages.findTop())).isOne();
    }
}
