package vn.oks.catalog.adapter.in.web;

import static org.hamcrest.Matchers.contains;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static vn.oks.catalog.CatalogTestData.unique;
import static vn.oks.catalog.ContentBuilder.content;
import static vn.oks.catalog.ContentBuilder.full;

import java.net.URI;
import java.util.List;
import java.util.stream.IntStream;
import org.junit.jupiter.api.BeforeEach;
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

/** The public lists of products through the security chain, as an anonymous client. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("api")
@TestPropertySource(properties = "oks.media.public-base-url=" + PageTestPictures.BASE_URL)
@Import({TestcontainersConfiguration.class, CatalogTestData.class, PageTestPictures.class})
@Transactional
class ProductListApiTests {

    private static final String ALL = "/api/v1/products";

    @Autowired
    private MockMvc mvc;

    @Autowired
    private CatalogTestData data;

    @Autowired
    private JdbcTemplate jdbc;

    private Category plc;

    @BeforeEach
    void onlyWhatTheTestMakes() {
        // The database is shared; this transaction does not see what others have left there.
        jdbc.update("delete from catalog.product_page_view");
        plc = data.category("PLC", null);
    }

    @Test
    void aListHasTheCardsAndHowManyThereAre() throws Exception {
        Product bare = data.shown(content().primary(plc));
        Product rich = data.shown(full(data.brand("Siemens"), plc, plc));
        data.shown(content().primary(plc).status(ProductStatus.DRAFT));
        String expected = """
                {
                  "items": [
                    {
                      "id": "%s",
                      "slug": "%s",
                      "name": "PLC S7-200",
                      "brandName": "Siemens",
                      "variantId": "%s",
                      "sku": "6ES7-224",
                      "price": {"amount": "1250000.50", "currency": "VND"},
                      "image": {
                        "url": "https://cdn.oks.vn/front.jpg",
                        "alt": "Mặt trước",
                        "width": 800,
                        "height": 600,
                        "variants": [],
                        "fallbackUrl": null
                      }
                    },
                    {
                      "id": "%s",
                      "slug": "%s",
                      "name": "Passbox",
                      "brandName": null,
                      "variantId": "%s",
                      "sku": null,
                      "price": null,
                      "image": null
                    }
                  ],
                  "page": 1,
                  "pageSize": 24,
                  "totalItems": 2,
                  "totalPages": 1
                }
                """.formatted(
                rich.id().value(), slug(rich), variantId(rich), bare.id().value(), slug(bare), variantId(bare));

        for (String list : lists()) {
            mvc.perform(get(list))
                    .andExpect(status().isOk())
                    .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "public, max-age=60"))
                    .andExpect(MockMvcResultMatchers.content().json(expected, JsonCompareMode.STRICT));
        }
    }

    @Test
    void theNewestComeFirstUnlessTheNameIsAskedFor() throws Exception {
        Product b = data.shown(content().primary(plc).name("B"));
        Product c = data.shown(content().primary(plc).name("C"));
        Product a = data.shown(content().primary(plc).name("A"));

        for (String list : lists()) {
            expectSlugs(mvc.perform(get(list)), a, c, b);
            expectSlugs(mvc.perform(get(list).param("sort", "newest")), a, c, b);
            expectSlugs(mvc.perform(get(list).param("sort", "name-asc")), a, b, c);
            expectSlugs(mvc.perform(get(list).param("sort", "name-desc")), c, b, a);
        }
    }

    @Test
    void aPageHasTwentyFourProductsAndTheLastOneTheRest() throws Exception {
        List<Product> products = IntStream.range(0, 25)
                .mapToObj(i -> data.shown(content().primary(plc)))
                .toList();

        for (String list : lists()) {
            mvc.perform(get(list).param("page", "1"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.items.length()").value(24))
                    .andExpect(jsonPath("$.totalItems").value(25))
                    .andExpect(jsonPath("$.totalPages").value(2));
            expectSlugs(mvc.perform(get(list).param("page", "2")), products.getFirst())
                    .andExpect(jsonPath("$.page").value(2))
                    .andExpect(jsonPath("$.pageSize").value(24))
                    .andExpect(jsonPath("$.totalItems").value(25))
                    .andExpect(jsonPath("$.totalPages").value(2));
            for (String beyond : new String[] {"3", "9999"}) {
                expectProblem(mvc.perform(get(list).param("page", beyond)), 404, "platform.not-found");
            }
        }
    }

    @Test
    void anEmptyListHasAFirstPageAndNoOther() throws Exception {
        for (String list : lists()) {
            mvc.perform(get(list))
                    .andExpect(status().isOk())
                    .andExpect(MockMvcResultMatchers.content()
                            .json(
                                    "{\"items\": [], \"page\": 1, \"pageSize\": 24, \"totalItems\": 0, \"totalPages\": 0}",
                                    JsonCompareMode.STRICT));
            expectProblem(mvc.perform(get(list).param("page", "2")), 404, "platform.not-found");
        }
    }

    /** One way only to write a page: each of them is kept by the caches. */
    @ParameterizedTest
    @ValueSource(
            strings = {"0", "-1", "abc", "", " ", "+1", " 1", "01", "1.0", "0x1", "10000", "99999999999", "1,2", "१"})
    void whatIsNoPageNumberIsRefused(String page) throws Exception {
        for (String list : lists()) {
            expectProblem(mvc.perform(get(list).param("page", page)), 400, "platform.invalid-paging");
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"price", "", "NEWEST", "name", "-name", "name-asc,newest", " newest"})
    void anOrderNobodyOffersIsRefused(String sort) throws Exception {
        for (String list : lists()) {
            expectProblem(mvc.perform(get(list).param("sort", sort)), 400, "platform.invalid-sort");
        }
    }

    /** Not the first or the last of them: which one a cache in front would mean is anybody's guess. */
    @Test
    void aRepeatedParameterIsRefused() throws Exception {
        for (String list : lists()) {
            for (String pages : new String[] {"page=1&page=2", "page=1&page=1"}) {
                expectProblem(mvc.perform(get(URI.create(list + "?" + pages))), 400, "platform.invalid-paging");
            }
            for (String orders : new String[] {"sort=newest&sort=name-asc", "sort=newest&sort=newest"}) {
                expectProblem(mvc.perform(get(URI.create(list + "?" + orders))), 400, "platform.invalid-sort");
            }
        }
    }

    @Test
    void aSizeCannotBeAskedFor() throws Exception {
        data.shown(content().primary(plc));
        data.shown(content().primary(plc));

        for (String list : lists()) {
            mvc.perform(get(list).param("size", "1").param("pageSize", "1"))
                    .andExpect(jsonPath("$.items.length()").value(2))
                    .andExpect(jsonPath("$.pageSize").value(24));
        }
    }

    @Test
    void aProductWithoutACategoryIsAmongAllProductsOnly() throws Exception {
        Product product = data.shown(content());

        expectSlugs(mvc.perform(get(ALL)), product);
        mvc.perform(get(ofCategory(slug(plc))))
                .andExpect(jsonPath("$.totalItems").value(0));
    }

    @Test
    void aCategoryListsWhatIsInsideItsSubcategoriesOnce() throws Exception {
        Category siemens = data.category("PLC Siemens", plc);
        Product product = data.shown(content().primary(siemens).categories(plc.id()));
        data.shown(content().primary(data.category("Pumps", null)));

        expectSlugs(mvc.perform(get(ofCategory(slug(plc)))), product)
                .andExpect(jsonPath("$.totalItems").value(1));
    }

    @Test
    void theListOfWhatIsNoCategoryIsNotFound() throws Exception {
        Product product = data.complete(content().primary(plc));
        String former = slug(plc);
        data.change(plc, new Category.Content("PLC", unique("plc"), null, 0, null, null));

        for (String slug : new String[] {slug(product), former, unique("unknown"), "%FF%FE"}) {
            expectProblem(mvc.perform(get(URI.create(ofCategory(slug)))), 404, "platform.not-found");
        }
    }

    @Test
    void theEndpointsOnlyRead() throws Exception {
        for (String list : lists()) {
            mvc.perform(post(list)).andExpect(status().isForbidden());
        }
    }

    /** With the same products in both, unless a test says otherwise. */
    private List<String> lists() {
        return List.of(ALL, ofCategory(slug(plc)));
    }

    private static String ofCategory(String slug) {
        return "/api/v1/categories/" + slug + "/products";
    }

    private static ResultActions expectSlugs(ResultActions response, Product... products) throws Exception {
        Object[] slugs = IntStream.range(0, products.length)
                .mapToObj(i -> slug(products[i]))
                .toArray();
        return response.andExpect(status().isOk()).andExpect(jsonPath("$.items[*].slug", contains(slugs)));
    }

    private static void expectProblem(ResultActions response, int status, String code) throws Exception {
        response.andExpect(status().is(status))
                .andExpect(header().string(HttpHeaders.CONTENT_TYPE, "application/problem+json"))
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
                .andExpect(jsonPath("$.code").value(code));
    }

    private static String slug(Category category) {
        return category.content().slug();
    }

    private static String slug(Product product) {
        return product.content().slug();
    }

    private static Object variantId(Product product) {
        return product.content().variants().getFirst().id().value();
    }
}
