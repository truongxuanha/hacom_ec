package vn.oks.catalog.adapter.in.web;

import static org.assertj.core.api.Assertions.catchThrowableOfType;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static vn.oks.catalog.CatalogTestData.unique;

import java.time.Duration;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.json.JsonCompareMode;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Transactional;
import vn.oks.TestcontainersConfiguration;
import vn.oks.catalog.CatalogTestData;
import vn.oks.catalog.ContentBuilder;
import vn.oks.catalog.PageTestPictures;
import vn.oks.catalog.domain.HttpsUrl;
import vn.oks.catalog.domain.MediaItem;
import vn.oks.catalog.domain.Product;
import vn.oks.catalog.domain.ProductStatus;
import vn.oks.media.adapter.out.http.HttpPictureSource;
import vn.oks.media.application.RejectedPicture;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("api")
@Import({TestcontainersConfiguration.class, CatalogTestData.class, PageTestPictures.class})
// MockMvc handles the request on the thread of the test, so it sees the data and nothing of it stays.
@Transactional
class PictureProblemApiTests {

    private static final String PATH = "/api/v1/admin/picture-problems";

    @Autowired
    private MockMvc mvc;

    @Autowired
    private CatalogTestData data;

    @Autowired
    private PageTestPictures pictures;

    @Autowired
    private JdbcTemplate jdbc;

    /** Those of other tests; they are back after the test. */
    @BeforeEach
    void noPictures() {
        jdbc.update("delete from media.unannounced");
        jdbc.update("delete from media.sources");
    }

    @Test
    void aProblemComesWithTheProductsThatShowThePicture() throws Exception {
        String url = address("cdn.oks.vn");
        Product inGallery = data.shown(ContentBuilder.content().name("B").media(picture(url)));
        Product inDescription =
                data.shown(ContentBuilder.content().name("A").description("<p><img src=\"" + url + "\"></p>"));
        data.shown(ContentBuilder.content().media(picture(address("cdn.oks.vn"))));
        pictures.reject(url, "Not a picture");

        report("catalog:read")
                .andExpect(status().isOk())
                .andExpect(content()
                        .json(
                                """
                                [
                                  {
                                    "sourceUrl": "%s",
                                    "rejected": true,
                                    "attempts": 0,
                                    "reason": "Not a picture",
                                    "products": [
                                      {"id": "%s", "name": "A", "slug": "%s"},
                                      {"id": "%s", "name": "B", "slug": "%s"}
                                    ]
                                  }
                                ]
                                """.formatted(
                                                url,
                                                inDescription.id().value(),
                                                inDescription.content().slug(),
                                                inGallery.id().value(),
                                                inGallery.content().slug()),
                                JsonCompareMode.STRICT));
    }

    /** Its picture has to be replaced before it is published, and before the former shop is gone. */
    @Test
    void aProblemOfADraftIsThereToo() throws Exception {
        String url = address("cdn.oks.vn");
        Product draft =
                data.shown(ContentBuilder.content().status(ProductStatus.DRAFT).media(picture(url)));
        pictures.reject(url, "Not a picture");

        report("catalog:read")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].sourceUrl").value(url))
                .andExpect(jsonPath("$[0].products.length()").value(1))
                .andExpect(
                        jsonPath("$[0].products[0].id").value(draft.id().value().toString()));
    }

    /** The shop shows pictures of other companies, which are not copied (spec section 9). */
    @Test
    void aPictureOfAHostThatIsNotAllowedIsThereWithTheReason() throws Exception {
        String url = address("vesinhkhuon.com");
        data.shown(ContentBuilder.content().media(picture(url)));
        RejectedPicture refusal = catchThrowableOfType(
                RejectedPicture.class,
                () -> new HttpPictureSource(List.of("bizweb.dktcdn.net"), Duration.ofSeconds(1), Duration.ofSeconds(1))
                        .fetch(url));
        pictures.reject(url, Objects.requireNonNull(refusal.getMessage()));

        report("catalog:read")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].sourceUrl").value(url))
                .andExpect(jsonPath("$[0].reason", containsString("allowed host")));
    }

    @Test
    void aPictureNoProductHasAnyMoreIsLeftOut() throws Exception {
        String url = address("cdn.oks.vn");
        Product product = data.shown(ContentBuilder.content().media(picture(url)));
        pictures.reject(url, "Not a picture");
        data.edit(product, ContentBuilder.like(product.content()).media());

        report("catalog:read").andExpect(status().isOk()).andExpect(content().json("[]", JsonCompareMode.STRICT));
    }

    @Test
    void onlyWhoMaySeeProductsMaySeeIt() throws Exception {
        mvc.perform(get(PATH))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("platform.unauthenticated"));
        report("catalog:write")
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("platform.forbidden"));
    }

    private ResultActions report(String authority) throws Exception {
        return mvc.perform(get(PATH)
                .with(user(UUID.randomUUID().toString()).authorities(AuthorityUtils.createAuthorityList(authority))));
    }

    private static MediaItem picture(String url) {
        return new MediaItem(new HttpsUrl(url), null, null, null);
    }

    private static String address(String host) {
        return "https://" + host + "/" + unique("picture") + ".jpg";
    }
}
