package vn.oks.catalog.adapter.in.web;

import static org.hamcrest.Matchers.contains;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static vn.oks.catalog.CatalogTestData.unique;
import static vn.oks.catalog.ContentBuilder.content;

import java.net.URI;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.json.JsonCompareMode;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.result.MockMvcResultMatchers;
import org.springframework.transaction.annotation.Transactional;
import vn.oks.TestcontainersConfiguration;
import vn.oks.catalog.CatalogTestData;
import vn.oks.catalog.PageTestPictures;
import vn.oks.catalog.domain.Category;
import vn.oks.catalog.domain.Product;
import vn.oks.catalog.domain.ProductStatus;

/** The public category endpoints through the security chain, as an anonymous client. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("api")
@TestPropertySource(properties = "oks.media.public-base-url=" + PageTestPictures.BASE_URL)
@Import({TestcontainersConfiguration.class, CatalogTestData.class, PageTestPictures.class})
@Transactional
class CategoryApiTests {

    private static final String CATEGORIES = "/api/v1/categories";

    @Autowired
    private MockMvc mvc;

    @Autowired
    private CatalogTestData data;

    @Autowired
    private JdbcTemplate jdbc;

    @Test
    void aCategoryIsServedWithWhatIsAboveAndBelowIt() throws Exception {
        Category automation = data.category("Automation", null);
        Category plc = data.category("PLC", automation);
        Category siemens = data.category("PLC Siemens", plc);
        Category compact = data.category("Compact", siemens);
        Category modular = data.category("Modular", siemens);
        place(siemens, 0, "PLC Siemens chính hãng", "Mua PLC Siemens");
        // Against the order they were made in.
        place(compact, 2, null, null);
        place(modular, 1, null, null);
        data.shown(content().primary(compact));
        data.shown(content().primary(compact).categories(siemens.id()));
        data.shown(content().primary(compact).status(ProductStatus.DRAFT));

        // Strict: a member too many fails as well.
        category(siemens)
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "public, max-age=60"))
                .andExpect(MockMvcResultMatchers.content()
                        .json(
                                """
                                {
                                  "id": "%s",
                                  "name": "PLC Siemens",
                                  "slug": "%s",
                                  "seoTitle": "PLC Siemens chính hãng",
                                  "seoDescription": "Mua PLC Siemens",
                                  "breadcrumb": [
                                    {"name": "Automation", "slug": "%s"},
                                    {"name": "PLC", "slug": "%s"}
                                  ],
                                  "children": [
                                    {"id": "%s", "name": "Modular", "slug": "%s", "productCount": 0},
                                    {"id": "%s", "name": "Compact", "slug": "%s", "productCount": 2}
                                  ]
                                }
                                """.formatted(
                                                siemens.id().value(),
                                                slug(siemens),
                                                slug(automation),
                                                slug(plc),
                                                modular.id().value(),
                                                slug(modular),
                                                compact.id().value(),
                                                slug(compact)),
                                JsonCompareMode.STRICT));
    }

    @Test
    void whatACategoryDoesNotHaveIsNullOrEmptyAndNeverLeftOut() throws Exception {
        Category pumps = data.category("Pumps", null);

        category(pumps)
                .andExpect(status().isOk())
                .andExpect(MockMvcResultMatchers.content()
                        .json("""
                                {
                                  "id": "%s",
                                  "name": "Pumps",
                                  "slug": "%s",
                                  "seoTitle": null,
                                  "seoDescription": null,
                                  "breadcrumb": [],
                                  "children": []
                                }
                                """.formatted(pumps.id().value(), slug(pumps)), JsonCompareMode.STRICT));
    }

    @Test
    void theTopCategoriesComeByTheirPositionWithWhatIsInsideThem() throws Exception {
        // The database is shared; this transaction does not see what others have left there.
        jdbc.update("delete from catalog.category_products");
        jdbc.update("update catalog.products set primary_category_id = null");
        jdbc.update("delete from catalog.product_categories");
        jdbc.update("delete from catalog.categories");
        Category pumps = data.category("Pumps", null);
        Category automation = data.category("Automation", null);
        Category plc = data.category("PLC", automation);
        place(pumps, 2, null, null);
        place(automation, 1, null, null);
        // In the subcategory and in the category itself, and still one product.
        data.shown(content().primary(plc).categories(automation.id()));

        mvc.perform(get(CATEGORIES))
                .andExpect(status().isOk())
                .andExpect(MockMvcResultMatchers.content()
                        .json(
                                """
                                [
                                  {"id": "%s", "name": "Automation", "slug": "%s", "productCount": 1},
                                  {"id": "%s", "name": "Pumps", "slug": "%s", "productCount": 0}
                                ]
                                """.formatted(
                                                automation.id().value(),
                                                slug(automation),
                                                pumps.id().value(),
                                                slug(pumps)),
                                JsonCompareMode.STRICT));
    }

    @Test
    void categoriesAtTheSamePositionKeepTheOrderTheyWereMadeIn() throws Exception {
        Category parent = data.category("Automation", null);
        Category first = data.category("Z", parent);
        Category second = data.category("A", parent);

        category(parent).andExpect(jsonPath("$.children[*].slug", contains(slug(first), slug(second))));
    }

    @Test
    void theSlugOfSomethingElseIsNotFound() throws Exception {
        Product product = data.complete(content());

        expectNotFound(mvc.perform(get(CATEGORIES + "/" + product.content().slug())));
        expectNotFound(mvc.perform(get(CATEGORIES + "/" + unique("unknown"))));
    }

    /** Where it leads is for the routes to say, as for products. */
    @Test
    void aFormerSlugIsNotFound() throws Exception {
        Category plc = data.category("PLC", null);
        String former = slug(plc);
        data.change(plc, new Category.Content("PLC", unique("plc"), null, 0, null, null));

        expectNotFound(mvc.perform(get(CATEGORIES + "/" + former)));
    }

    @ParameterizedTest
    @ValueSource(strings = {"PLC", "a%20b", "%C4%91i%E1%BB%87n", "%FF%FE", "'%22"})
    void textThatCannotBeASlugIsNotFound(String escaped) throws Exception {
        expectNotFound(mvc.perform(get(URI.create(CATEGORIES + "/" + escaped))));
    }

    @Test
    void theEndpointsOnlyRead() throws Exception {
        Category plc = data.category("PLC", null);

        mvc.perform(post(CATEGORIES)).andExpect(status().isForbidden());
        mvc.perform(post(CATEGORIES + "/" + slug(plc))).andExpect(status().isForbidden());
    }

    private ResultActions category(Category category) throws Exception {
        return mvc.perform(get(CATEGORIES + "/" + slug(category)));
    }

    private void place(Category category, int position, @Nullable String seoTitle, @Nullable String seoDescription) {
        Category.Content content = category.content();
        data.change(
                category,
                new Category.Content(
                        content.name(), content.slug(), content.parentId(), position, seoTitle, seoDescription));
    }

    private static String slug(Category category) {
        return category.content().slug();
    }

    private static void expectNotFound(ResultActions response) throws Exception {
        response.andExpect(status().isNotFound())
                .andExpect(header().string(HttpHeaders.CONTENT_TYPE, "application/problem+json"))
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
                .andExpect(jsonPath("$.code").value("platform.not-found"));
    }
}
