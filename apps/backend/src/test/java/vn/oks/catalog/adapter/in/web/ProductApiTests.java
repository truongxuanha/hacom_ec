package vn.oks.catalog.adapter.in.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static vn.oks.catalog.CatalogTestData.unique;
import static vn.oks.catalog.ContentBuilder.content;
import static vn.oks.catalog.ContentBuilder.full;
import static vn.oks.catalog.ContentBuilder.like;
import static vn.oks.catalog.ContentBuilder.vnd;

import java.net.URI;
import java.util.Objects;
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
import vn.oks.catalog.ContentBuilder;
import vn.oks.catalog.PageTestPictures;
import vn.oks.catalog.domain.Brand;
import vn.oks.catalog.domain.Category;
import vn.oks.catalog.domain.HttpsUrl;
import vn.oks.catalog.domain.MediaItem;
import vn.oks.catalog.domain.Product;
import vn.oks.catalog.domain.ProductStatus;
import vn.oks.catalog.domain.Variant;
import vn.oks.catalog.domain.VariantId;
import vn.oks.shared.money.Money;

/** The public product endpoints through the security chain, as an anonymous client. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("api")
@TestPropertySource(properties = "oks.media.public-base-url=" + PageTestPictures.BASE_URL)
@Import({TestcontainersConfiguration.class, CatalogTestData.class, PageTestPictures.class})
// MockMvc handles the request on the thread of the test, so it sees the data and nothing of it stays.
@Transactional
class ProductApiTests {

    private static final String PRODUCTS = "/api/v1/products/";

    @Autowired
    private MockMvc mvc;

    @Autowired
    private CatalogTestData data;

    @Autowired
    private PageTestPictures pictures;

    @Autowired
    private JdbcTemplate jdbc;

    @Test
    void aPublishedProductIsServedWithEverythingOnItsPage() throws Exception {
        Brand siemens = data.brand("Siemens");
        Category automation = data.category("Automation", null);
        Category plc = data.category("PLC", automation);
        Product product = data.shown(full(siemens, plc, automation));

        // Strict: a member too many, such as whether a price is hidden, fails as well.
        product(product)
                .andExpect(status().isOk())
                .andExpect(MockMvcResultMatchers.content()
                        .json(
                                """
                                {
                                  "id": "%s",
                                  "slug": "%s",
                                  "name": "PLC S7-200",
                                  "brand": {"id": "%s", "name": "Siemens"},
                                  "primaryCategoryId": "%s",
                                  "breadcrumb": [
                                    {"id": "%s", "name": "Automation", "slug": "%s"},
                                    {"id": "%s", "name": "PLC", "slug": "%s"}
                                  ],
                                  "summary": "Bộ điều khiển\\nlập trình",
                                  "descriptionHtml": "<p>Mô tả \\"đầy đủ\\"</p>",
                                  "specifications": [
                                    {"label": "Điện áp", "value": "220 V"},
                                    {"label": "Công suất", "value": "750 W"}
                                  ],
                                  "variants": [
                                    {
                                      "id": "%s",
                                      "name": "CPU 224",
                                      "sku": "6ES7-224",
                                      "price": {"amount": "1250000.50", "currency": "VND"}
                                    },
                                    {"id": "%s", "name": "CPU 226", "sku": "6ES7-226", "price": null}
                                  ],
                                  "media": [
                                    {
                                      "url": "https://cdn.oks.vn/front.jpg",
                                      "alt": "Mặt trước",
                                      "width": 800,
                                      "height": 600,
                                      "variants": [],
                                      "fallbackUrl": null
                                    },
                                    {
                                      "url": "https://cdn.oks.vn/back.jpg",
                                      "alt": null,
                                      "width": null,
                                      "height": null,
                                      "variants": [],
                                      "fallbackUrl": null
                                    }
                                  ],
                                  "documents": [{"name": "Catalogue", "url": "https://cdn.oks.vn/s7.pdf"}],
                                  "seoTitle": "PLC S7-200 chính hãng",
                                  "seoDescription": "Mua PLC S7-200"
                                }
                                """.formatted(
                                                product.id().value(),
                                                slug(product),
                                                siemens.id().value(),
                                                plc.id().value(),
                                                automation.id().value(),
                                                automation.content().slug(),
                                                plc.id().value(),
                                                plc.content().slug(),
                                                variantId(product, 0),
                                                variantId(product, 1)),
                                JsonCompareMode.STRICT));
    }

    /** What most products of the former site are like. */
    @Test
    void whatAProductDoesNotHaveIsNullOrEmptyAndNeverLeftOut() throws Exception {
        Product product = data.shown(content());

        product(product)
                .andExpect(status().isOk())
                .andExpect(MockMvcResultMatchers.content()
                        .json(
                                """
                                {
                                  "id": "%s",
                                  "slug": "%s",
                                  "name": "Passbox",
                                  "brand": null,
                                  "primaryCategoryId": null,
                                  "breadcrumb": [],
                                  "summary": null,
                                  "descriptionHtml": null,
                                  "specifications": [],
                                  "variants": [{"id": "%s", "name": null, "sku": null, "price": null}],
                                  "media": [],
                                  "documents": [],
                                  "seoTitle": null,
                                  "seoDescription": null
                                }
                                """.formatted(product.id().value(), slug(product), variantId(product, 0)),
                                JsonCompareMode.STRICT));
    }

    @Test
    void aHiddenPriceLooksLikeNoPrice() throws Exception {
        VariantId id = VariantId.newId();
        Product product = data.shown(content().variants(priced(id, null, true)));
        String withoutPrice = body(product(product));

        data.edit(product, like(product.content()).variants(priced(id, vnd("987654321"), false)));

        assertThat(body(product(product))).isEqualTo(withoutPrice);
        // The first answer had a price to hide in the second one: shown, it makes a difference.
        data.edit(product, like(product.content()).variants(priced(id, vnd("987654321"), true)));
        assertThat(body(product(product))).contains("987654321");
    }

    @Test
    void aClientWithTheCurrentPageGetsNoBody() throws Exception {
        Product product = data.shown(content());
        String etag =
                etag(product(product).andExpect(header().string(HttpHeaders.CACHE_CONTROL, "public, max-age=60")));

        mvc.perform(get(PRODUCTS + slug(product)).header(HttpHeaders.IF_NONE_MATCH, etag))
                .andExpect(status().isNotModified())
                .andExpect(header().string(HttpHeaders.ETAG, etag))
                .andExpect(MockMvcResultMatchers.content().string(""));
    }

    @Test
    void aClientWithAFormerPageGetsTheNewOne() throws Exception {
        Product product = data.shown(content());
        String former = etag(product(product));
        data.edit(product, like(product.content()).name("Passbox 2"));

        String current = etag(mvc.perform(get(PRODUCTS + slug(product)).header(HttpHeaders.IF_NONE_MATCH, former))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("Passbox 2")));

        assertThat(current).isNotEqualTo(former);
    }

    /** Taken down and put back with other content: the tag of the time before must not match. */
    @Test
    void anEntityTagIsNotUsedAgainAfterUnpublishing() throws Exception {
        Product product = data.shown(content());
        String former = etag(product(product));
        data.edit(product, like(product.content()).status(ProductStatus.DRAFT));
        data.edit(product, like(product.content()).name("Passbox 2"));

        mvc.perform(get(PRODUCTS + slug(product)).header(HttpHeaders.IF_NONE_MATCH, former))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("Passbox 2"));
    }

    @Test
    void relatedProductsComeAsCards() throws Exception {
        Brand siemens = data.brand("Siemens");
        Category plc = data.category("PLC", null);
        Product product = data.shown(content().primary(plc).brand(siemens));
        Product sameBrand = data.shown(full(siemens, plc, plc));
        Product bare = data.shown(content().primary(plc));

        related(slug(product))
                .andExpect(status().isOk())
                .andExpect(MockMvcResultMatchers.content()
                        .json(
                                """
                                [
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
                                ]
                                """.formatted(
                                                sameBrand.id().value(),
                                                slug(sameBrand),
                                                variantId(sameBrand, 0),
                                                bare.id().value(),
                                                slug(bare),
                                                variantId(bare, 0)),
                                JsonCompareMode.STRICT));
    }

    @Test
    void aPictureThatIsReadyIsServedInItsSizes() throws Exception {
        Category plc = data.category("PLC", null);
        String url = "https://cdn.oks.vn/" + unique("ready") + ".jpg";
        ContentBuilder content = content()
                .primary(plc)
                .media(new MediaItem(new HttpsUrl(url), "Mặt trước", 800, 600))
                .description("<p><img src=\"" + url + "\"></p>");
        Product product = data.shown(content);
        pictures.finish(url, '7');
        data.rebuild(product);
        Product neighbour = data.shown(content().primary(plc));
        String files = PageTestPictures.BASE_URL + "/i/" + "7".repeat(64) + "/";
        String image = """
                {
                  "url": "%s",
                  "alt": "Mặt trước",
                  "width": 300,
                  "height": 200,
                  "variants": [{"width": 160, "url": "%s160.avif"}, {"width": 300, "url": "%s300.avif"}],
                  "fallbackUrl": "%s300.jpg"
                }
                """.formatted(url, files, files, files);

        product(product)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.descriptionHtml", containsString("<picture><source type=\"image/avif\"")))
                .andExpect(MockMvcResultMatchers.content().json("{\"media\": [" + image + "]}"));
        related(slug(neighbour)).andExpect(MockMvcResultMatchers.content().json("[{\"image\": " + image + "}]"));
    }

    /** As they are between the deployment and the end of the job that builds them again. */
    @Test
    void aPageStoredBeforeThereWereVariantsIsServed() throws Exception {
        Category plc = data.category("PLC", null);
        Product product = data.shown(full(data.brand("Siemens"), plc, plc));
        Product neighbour = data.shown(content().primary(plc));
        assertThat(jdbc.update("""
                        update catalog.product_page_view
                        set page = jsonb_set(page, '{media}', (
                                select jsonb_agg(image - 'variants' - 'fallbackUrl')
                                from jsonb_array_elements(page -> 'media') image)),
                            card = card #- '{image,variants}' #- '{image,fallbackUrl}'
                        where product_id = ?
                        """, product.id().value())).isOne();

        product(product)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.media.length()").value(2))
                .andExpect(jsonPath("$.media[0].variants").isEmpty())
                .andExpect(jsonPath("$.media[0].variants").isArray())
                .andExpect(jsonPath("$.media[0].fallbackUrl").value(nullValue()));
        related(slug(neighbour))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].image.url").value("https://cdn.oks.vn/front.jpg"))
                .andExpect(jsonPath("$[0].image.variants").isArray())
                .andExpect(jsonPath("$[0].image.variants").isEmpty())
                .andExpect(jsonPath("$[0].image.fallbackUrl").value(nullValue()));
    }

    @Test
    void aProductWithoutACategoryOrNeighboursHasAnEmptyList() throws Exception {
        Product uncategorised = data.shown(content());
        Product alone = data.shown(content().primary(data.category("PLC", null)));

        for (Product product : new Product[] {uncategorised, alone}) {
            related(slug(product))
                    .andExpect(status().isOk())
                    .andExpect(MockMvcResultMatchers.content().json("[]", JsonCompareMode.STRICT));
        }
    }

    @Test
    void aDraftIsAsUnknownAsASlugNobodyHas() throws Exception {
        // In a category with a published product, which would be its related one.
        Category plc = data.category("PLC", null);
        data.shown(content().primary(plc));
        Product draft = data.shown(content().primary(plc).status(ProductStatus.DRAFT));

        for (String slug : new String[] {slug(draft), unique("unknown")}) {
            expectNotFound(mvc.perform(get(PRODUCTS + slug)));
            expectNotFound(related(slug));
        }
    }

    /** Escaped as a client sends them: capitals, a space, Vietnamese, bytes that are no UTF-8, quotes, 3,000 characters. */
    @ParameterizedTest
    @ValueSource(
            strings = {
                "Passbox",
                "pass%20box",
                "%C4%91i%E1%BB%87n",
                "%FF%FE",
                "-passbox",
                "pass_box.html",
                "'%22",
                "long"
            })
    void textThatCannotBeASlugIsNotFound(String escaped) throws Exception {
        String slug = escaped.equals("long") ? "a".repeat(3000) : escaped;

        expectNotFound(mvc.perform(get(URI.create(PRODUCTS + slug))));
        expectNotFound(mvc.perform(get(URI.create(PRODUCTS + slug + "/related"))));
    }

    @Test
    void theEndpointsOnlyRead() throws Exception {
        Product product = data.shown(content());

        mvc.perform(post(PRODUCTS + slug(product))).andExpect(status().isForbidden());
        mvc.perform(post(PRODUCTS + slug(product) + "/related")).andExpect(status().isForbidden());
    }

    private ResultActions product(Product product) throws Exception {
        return mvc.perform(get(PRODUCTS + slug(product)));
    }

    private ResultActions related(String slug) throws Exception {
        return mvc.perform(get(PRODUCTS + slug + "/related"));
    }

    private static void expectNotFound(ResultActions response) throws Exception {
        response.andExpect(status().isNotFound())
                .andExpect(header().string(HttpHeaders.CONTENT_TYPE, "application/problem+json"))
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
                .andExpect(jsonPath("$.code").value("platform.not-found"));
    }

    private static String etag(ResultActions response) throws Exception {
        String etag =
                response.andExpect(status().isOk()).andReturn().getResponse().getHeader(HttpHeaders.ETAG);
        assertThat(etag).matches("\"[0-9]+\"");
        return Objects.requireNonNull(etag);
    }

    private static String body(ResultActions response) throws Exception {
        return response.andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
    }

    private static Variant priced(VariantId id, @Nullable Money price, boolean visible) {
        return new Variant(id, null, null, price, visible, null);
    }

    private static String slug(Product product) {
        return product.content().slug();
    }

    private static Object variantId(Product product, int index) {
        return product.content().variants().get(index).id().value();
    }
}
