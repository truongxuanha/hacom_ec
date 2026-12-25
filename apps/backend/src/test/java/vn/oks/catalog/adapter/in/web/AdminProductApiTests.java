package vn.oks.catalog.adapter.in.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static vn.oks.catalog.CatalogTestData.unique;
import static vn.oks.catalog.ContentBuilder.content;
import static vn.oks.catalog.ContentBuilder.full;
import static vn.oks.jooq.identity.Tables.AUDIT_LOG;

import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.IntFunction;
import java.util.function.Supplier;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import org.jooq.DSLContext;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.event.ApplicationEvents;
import org.springframework.test.context.event.RecordApplicationEvents;
import org.springframework.test.json.JsonCompareMode;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.result.MockMvcResultMatchers;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;
import vn.oks.TestcontainersConfiguration;
import vn.oks.catalog.CatalogTestData;
import vn.oks.catalog.ContentBuilder;
import vn.oks.catalog.adapter.in.web.AdminProductClient.Form;
import vn.oks.catalog.application.port.out.ProductRepository;
import vn.oks.catalog.domain.Brand;
import vn.oks.catalog.domain.Category;
import vn.oks.catalog.domain.Product;
import vn.oks.catalog.domain.ProductContent;
import vn.oks.catalog.domain.ProductId;
import vn.oks.catalog.domain.ProductStatus;
import vn.oks.catalog.domain.Variant;
import vn.oks.catalog.events.ProductsChanged;
import vn.oks.catalog.events.ProductsChanged.CategoryPage;
import vn.oks.catalog.events.ProductsChanged.Change;
import vn.oks.jooq.identity.tables.records.AuditLogRecord;
import vn.oks.routing.RouteLookup;

/**
 * Viewing and editing a product, through the security chain. Every request has a transaction of its own, as in production:
 * in one of the test, a refused edit would leave what it had written before it was refused.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("api")
@Import({TestcontainersConfiguration.class, CatalogTestData.class})
@RecordApplicationEvents
class AdminProductApiTests {

    @Autowired
    private MockMvc mvc;

    @Autowired
    private JsonMapper json;

    @Autowired
    private CatalogTestData data;

    @Autowired
    private ProductRepository products;

    @Autowired
    private RouteLookup routes;

    @Autowired
    private DSLContext dsl;

    @Autowired
    private PlatformTransactionManager transactions;

    @Autowired
    private ApplicationEvents events;

    private AdminProductClient admin;

    @BeforeEach
    void anEditor() {
        admin = new AdminProductClient(mvc, json);
    }

    @Test
    void aProductIsShownWithEverythingThatCanBeEdited() throws Exception {
        Brand siemens = stored(() -> data.brand("Siemens"));
        Category automation = stored(() -> data.category("Automation", null));
        Category plc = stored(() -> data.category("PLC", automation));
        Product product = complete(full(siemens, plc, automation));

        admin.read(product)
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.ETAG, "\"0\""))
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
                .andExpect(MockMvcResultMatchers.content()
                        .json(
                                """
                                {
                                  "id": "%s",
                                  "name": "PLC S7-200",
                                  "slug": "%s",
                                  "status": "PUBLISHED",
                                  "brandId": "%s",
                                  "primaryCategoryId": "%s",
                                  "categoryIds": ["%s", "%s"],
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
                                      "price": {"amount": "1250000.50", "currency": "VND"},
                                      "priceVisible": true
                                    },
                                    {
                                      "id": "%s",
                                      "name": "CPU 226",
                                      "sku": "6ES7-226",
                                      "price": {"amount": "987654321.00", "currency": "VND"},
                                      "priceVisible": false
                                    }
                                  ],
                                  "media": [
                                    {
                                      "url": "https://cdn.oks.vn/front.jpg",
                                      "alt": "Mặt trước",
                                      "width": 800,
                                      "height": 600
                                    },
                                    {"url": "https://cdn.oks.vn/back.jpg", "alt": null, "width": null, "height": null}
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
                                                // UUIDv7: the older category comes first.
                                                automation.id().value(),
                                                plc.id().value(),
                                                variantId(product, 0),
                                                variantId(product, 1)),
                                JsonCompareMode.STRICT));
    }

    @Test
    void aDraftIsShownTooAndAnUnknownProductIsNotFound() throws Exception {
        Product draft = complete(content().status(ProductStatus.DRAFT));
        admin.read(draft)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("DRAFT"));

        Product unknown = Product.create(ProductId.newId(), null, content().build());
        expectProblem(admin.read(unknown), 404, "platform.not-found");
        expectProblem(admin.save(unknown, admin.open(draft)), 404, "platform.not-found");
    }

    @Test
    void anEditReplacesTheWholeProductAndIsOnItsPageAtOnce() throws Exception {
        Brand siemens = stored(() -> data.brand("Siemens"));
        Category plc = stored(() -> data.category("PLC", null));
        Product product = complete(content());
        String slug = unique("plc");
        ObjectNode wanted = (ObjectNode)
                json.readTree("""
                {
                  "name": "  PLC S7-200 ",
                  "slug": "%s",
                  "status": "PUBLISHED",
                  "brandId": "%s",
                  "primaryCategoryId": "%s",
                  "categoryIds": [],
                  "summary": "Tóm tắt",
                  "descriptionHtml": "<h1 style=\\"color:red\\">Mô tả</h1><script>alert(1)</script>",
                  "specifications": [{"label": "Điện áp", "value": "220 V"}],
                  "variants": [
                    {
                      "id": "%s",
                      "name": "CPU 224",
                      "sku": "6ES7",
                      "price": {"amount": "1250000", "currency": "VND"},
                      "priceVisible": true
                    }
                  ],
                  "media": [{"url": "https://cdn.oks.vn/a.jpg", "alt": "Ảnh", "width": 8, "height": 6}],
                  "documents": [{"name": "Catalogue", "url": "https://cdn.oks.vn/s7.pdf"}],
                  "seoTitle": "Tiêu đề",
                  "seoDescription": "Mô tả ngắn"
                }
                """.formatted(slug, siemens.id().value(), plc.id().value(), variantId(product, 0)));

        String answer = body(admin.save(product, new Form(wanted, "\"0\""))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.ETAG, "\"1\"")));

        // What is stored, not what was sent.
        ObjectNode expected = wanted.deepCopy();
        expected.put("id", product.id().value().toString());
        expected.put("name", "PLC S7-200");
        expected.put("descriptionHtml", "<h2>Mô tả</h2>");
        expected.putArray("categoryIds").add(plc.id().value().toString());
        ((ObjectNode) expected.at("/variants/0/price")).put("amount", "1250000.00");
        assertThat(json.readTree(answer)).isEqualTo(expected);
        Form reopened = admin.open(product);
        assertThat(reopened.content()).isEqualTo(expected);
        assertThat(reopened.etag()).isEqualTo("\"1\"");
        mvc.perform(get("/api/v1/products/" + slug))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("PLC S7-200"))
                .andExpect(jsonPath("$.brand.name").value("Siemens"))
                .andExpect(jsonPath("$.descriptionHtml").value("<h2>Mô tả</h2>"));
        mvc.perform(get("/api/v1/routes/" + slug(product)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.slug").value(slug))
                .andExpect(jsonPath("$.moved").value(true));
    }

    @Test
    void anEditSaysWhichVersionItIsBasedOn() throws Exception {
        Product product = complete(content());
        Form opened = admin.open(product);
        String unchanged = opened.content().toString();
        opened.content().put("name", "Mine");

        expectProblem(
                mvc.perform(AdminProductClient.request(product, opened.content().toString())
                        .with(admin.signedIn("catalog:write"))
                        .with(csrf())),
                428,
                "platform.precondition-required");
        admin.edit(product, form -> form.put("name", "Theirs")).andExpect(status().isOk());
        expectProblem(admin.save(product, opened), 412, "platform.precondition-failed");
        // Not even when it would put back what was there before.
        expectProblem(
                admin.save(product, new Form((ObjectNode) json.readTree(unchanged), opened.etag())),
                412,
                "platform.precondition-failed");

        assertThat(admin.open(product).content().path("name").stringValue()).isEqualTo("Theirs");
    }

    @Test
    void whoIsNotSignedInOrLacksThePermissionIsRefused() throws Exception {
        Product product = complete(content());
        Form form = admin.open(product);
        form.content().put("name", "Changed");
        String body = form.content().toString();

        expectProblem(mvc.perform(get(AdminProductClient.path(product))), 401, "platform.unauthenticated");
        expectProblem(
                mvc.perform(AdminProductClient.request(product, body)
                        .header(HttpHeaders.IF_MATCH, form.etag())
                        .with(csrf())),
                401,
                "platform.unauthenticated");
        expectProblem(
                mvc.perform(get(AdminProductClient.path(product)).with(admin.signedIn("content:write"))),
                403,
                "platform.forbidden");
        expectProblem(
                mvc.perform(AdminProductClient.request(product, body)
                        .header(HttpHeaders.IF_MATCH, form.etag())
                        .with(admin.signedIn("catalog:read"))
                        .with(csrf())),
                403,
                "platform.forbidden");
        expectProblem(
                mvc.perform(AdminProductClient.request(product, body)
                        .header(HttpHeaders.IF_MATCH, form.etag())
                        .with(admin.signedIn("catalog:write"))),
                403,
                "platform.forbidden");

        assertUntouched(product);
    }

    @Test
    void aSlugOfAnotherProductIsRefusedAndNothingIsWritten() throws Exception {
        Product other = complete(content());
        String former = slug(other);
        admin.edit(other, form -> form.put("slug", unique("other"))).andExpect(status().isOk());
        Product product = complete(content());

        // Taken, now and in the past.
        for (String taken : List.of(admin.open(other).content().path("slug").stringValue(), former)) {
            expectProblem(
                    admin.edit(product, form -> form.put("name", "Changed").put("slug", taken)),
                    409,
                    "routing.slug-taken");
        }
        expectProblem(admin.edit(product, form -> form.put("slug", "Not a slug")), 400, "routing.invalid-slug");
        expectProblem(admin.edit(product, form -> form.put("slug", "admin")), 400, "routing.invalid-slug");

        assertUntouched(product);
    }

    @Test
    void aBrandOrCategoryThatDoesNotExistIsRefused() throws Exception {
        Category plc = stored(() -> data.category("PLC", null));
        Product product = complete(content());
        String nobody = UUID.randomUUID().toString();

        expectProblem(admin.edit(product, form -> form.put("brandId", nobody)), 422, "catalog.unknown-brand");
        expectProblem(
                admin.edit(product, form -> form.put("primaryCategoryId", nobody)), 422, "catalog.unknown-category");
        expectProblem(
                admin.edit(
                        product,
                        form -> form.putArray("categoryIds")
                                .add(plc.id().value().toString())
                                .add(nobody)),
                422,
                "catalog.unknown-category");

        assertUntouched(product);
    }

    /** Baskets and quotation requests refer to the ids, and the next import to the source ids. */
    @Test
    void variantsKeepTheirIdsAndNewOnesGetOne() throws Exception {
        Brand siemens = stored(() -> data.brand("Siemens"));
        Category plc = stored(() -> data.category("PLC", null));
        Product product = complete(full(siemens, plc, plc));

        admin.edit(product, form -> {
                    ArrayNode variants = (ArrayNode) form.path("variants");
                    JsonNode first = variants.get(0).deepCopy();
                    JsonNode second = variants.get(1).deepCopy();
                    variants.removeAll()
                            .add(second)
                            .add(variant(null).put("name", "CPU 228"))
                            .add(first);
                })
                .andExpect(status().isOk());

        List<Variant> variants = storedContent(product).variants();
        assertThat(variants).extracting(Variant::name).containsExactly("CPU 226", "CPU 228", "CPU 224");
        assertThat(variants).extracting(Variant::sourceId).containsExactly("v-2", null, "v-1");
        assertThat(variants.get(0).id().value()).isEqualTo(variantId(product, 1));
        assertThat(variants.get(2).id().value()).isEqualTo(variantId(product, 0));
        UUID added = variants.get(1).id().value();
        assertThat(added).isNotIn(variantId(product, 0), variantId(product, 1));

        admin.edit(product, form -> ((ArrayNode) form.path("variants")).remove(0))
                .andExpect(status().isOk());
        assertThat(storedContent(product).variants())
                .extracting(variant -> variant.id().value())
                .containsExactly(added, variantId(product, 0));
    }

    @Test
    void aVariantIdThatIsNotOneOfTheProductIsRefused() throws Exception {
        Product other = complete(content());
        Product product = complete(content());

        for (UUID foreign : List.of(variantId(other, 0), UUID.randomUUID())) {
            expectProblem(
                    admin.edit(product, form -> ((ArrayNode) form.path("variants")).add(variant(foreign))),
                    422,
                    "catalog.unknown-variant");
        }
        expectProblem(
                admin.edit(product, form -> ((ArrayNode) form.path("variants")).add(variant(variantId(product, 0)))),
                400,
                "catalog.invalid-product");

        assertUntouched(product);
        assertUntouched(other);
    }

    @Test
    void savingTheSameAgainWritesNothing() throws Exception {
        Brand siemens = stored(() -> data.brand("Siemens"));
        Category automation = stored(() -> data.category("Automation", null));
        Category plc = stored(() -> data.category("PLC", null));
        Product product = complete(full(siemens, plc, automation));
        String before = admin.open(product).content().toString();

        admin.edit(product, form -> {})
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.ETAG, "\"0\""));
        // The same as well, once it is cleaned and in the form it is stored in.
        String answer = body(admin.edit(product, form -> {
                    form.put("name", " PLC S7-200 ");
                    form.put("descriptionHtml", "<p class=\"x\">Mô tả \"đầy đủ\"</p><script>alert(1)</script>");
                    form.putArray("categoryIds").add(automation.id().value().toString());
                    ((ObjectNode) form.at("/variants/1/price")).put("amount", "987654321");
                })
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.ETAG, "\"0\"")));

        assertThat(json.readTree(answer)).isEqualTo(json.readTree(before));
        assertUntouched(product);
    }

    /** Whoever holds a former address may have kept that it leads nowhere, or where it led. */
    @Test
    void aNewSlugOrVisibilityIsReportedWithEverySlugOfTheProduct() throws Exception {
        Product product = complete(content());
        String first = slug(product);
        String second = unique("second");
        String third = unique("third");

        admin.edit(product, form -> form.put("slug", second)).andExpect(status().isOk());
        assertThat(lastChange(product, 1).slugs()).containsExactlyInAnyOrder(first, second);

        admin.edit(product, form -> form.put("name", "Renamed")).andExpect(status().isOk());
        assertThat(lastChange(product, 2).slugs()).containsExactly(second);

        admin.edit(product, form -> form.put("status", "DRAFT")).andExpect(status().isOk());
        assertThat(lastChange(product, 3).slugs()).containsExactlyInAnyOrder(first, second);
        assertThat(routes.find(first)).isEmpty();

        // Nobody can see this one.
        admin.edit(product, form -> form.put("slug", third)).andExpect(status().isOk());
        assertThat(changes(product)).hasSize(3);

        admin.edit(product, form -> form.put("status", "PUBLISHED")).andExpect(status().isOk());
        assertThat(lastChange(product, 4).slugs()).containsExactlyInAnyOrder(first, second, third);
        assertThat(routes.find(first).orElseThrow().slug()).isEqualTo(third);
    }

    @Test
    void aProductPublishedForTheFirstTimeIsReported() throws Exception {
        Category plc = stored(() -> data.category("PLC", null));
        Product product = complete(content().status(ProductStatus.DRAFT).primary(plc));

        admin.edit(product, form -> form.put("status", "PUBLISHED")).andExpect(status().isOk());

        assertThat(changes(product))
                .containsExactly(new Change(
                        product.id().value(),
                        Set.of(slug(product)),
                        Set.of(new CategoryPage(plc.id().value(), plc.content().slug())),
                        true));
    }

    @Test
    void anEditOfTheDescriptionAloneLeavesTheListsOfTheCategoryAlone() throws Exception {
        Category plc = stored(() -> data.category("PLC", null));
        Product product = complete(content().primary(plc));

        admin.edit(product, form -> form.put("descriptionHtml", "<p>New</p>")).andExpect(status().isOk());

        assertThat(changes(product))
                .containsExactly(new Change(product.id().value(), Set.of(slug(product)), Set.of(), false));
    }

    @Test
    void anEditIsAuditedWithWhatChanged() throws Exception {
        Product product = complete(content().description("<p>Cũ</p>"));

        admin.edit(product, form -> {
                    form.put("name", "PLC").put("descriptionHtml", "<p>Mới hơn</p>");
                    ((ObjectNode) form.at("/variants/0")).put("sku", "6ES7");
                })
                .andExpect(status().isOk());

        AuditLogRecord entry = audit(product).getFirst();
        assertThat(audit(product)).hasSize(1);
        assertThat(entry.getActorId()).isEqualTo(admin.userId);
        assertThat(entry.getAction()).isEqualTo("catalog.product-updated");
        assertThat(entry.getEntityType()).isEqualTo("product");
        String variant = "{\"id\": \"%s\", \"name\": null, \"sku\": %s, \"price\": null, \"priceVisible\": true}";
        assertThat(json.readTree(entry.getChanges().data())).isEqualTo(json.readTree("""
                        {
                          "name": {"before": "Passbox", "after": "PLC"},
                          "descriptionHtml": {"before": "<p>Cũ</p>", "after": "<p>Mới hơn</p>"},
                          "variants": {"before": [%s], "after": [%s]}
                        }
                        """.formatted(
                        variant.formatted(variantId(product, 0), "null"),
                        variant.formatted(variantId(product, 0), "\"6ES7\""))));
    }

    static Stream<Consumer<ObjectNode>> tooMuch() {
        return Stream.of(
                form -> form.put("name", "a".repeat(301)),
                form -> form.put("name", " "),
                form -> form.put("slug", "a".repeat(201)),
                form -> form.put("summary", "a".repeat(5_001)),
                form -> form.put("descriptionHtml", "a".repeat(200_001)),
                form -> form.put("seoTitle", "a".repeat(301)),
                form -> form.put("seoDescription", "a".repeat(1_001)),
                form -> fill(form.putArray("specifications"), 101, AdminProductApiTests::specification),
                form -> fill(form.putArray("media"), 51, AdminProductApiTests::picture),
                form -> fill(form.putArray("documents"), 21, AdminProductApiTests::document),
                form -> fill(form.putArray("variants"), 101, i -> variant(null)),
                form -> fill(
                        form.putArray("categoryIds"),
                        101,
                        i -> form.stringNode(UUID.randomUUID().toString())),
                form -> form.putArray("variants"),
                form -> form.putNull("variants"),
                form -> form.putArray("specifications").addNull(),
                form -> form.putArray("specifications").add(specification(1).put("label", "a".repeat(201))),
                form -> form.putArray("specifications").add(specification(1).put("value", "a".repeat(2_001))),
                form -> form.putArray("media").add(picture(1).put("alt", "a".repeat(301))),
                form -> form.putArray("media").add(picture(1).put("url", "https://" + "a".repeat(2_000))),
                form -> form.putArray("documents").add(document(1).put("name", "a".repeat(301))),
                form -> form.putArray("variants").add(variant(null).put("sku", "a".repeat(101))),
                form -> form.putArray("variants").add(variant(null).put("name", "a".repeat(301))));
    }

    @ParameterizedTest
    @MethodSource("tooMuch")
    void whatIsMissingOrTooLongOrTooManyIsRefused(Consumer<ObjectNode> change) throws Exception {
        Product product = complete(content());

        expectProblem(admin.edit(product, change), 400, "platform.validation-failed")
                .andExpect(jsonPath("$.errors.length()").value(1));

        assertUntouched(product);
    }

    /** Also shows that such a request fits into what a body may have. */
    @Test
    void everythingAtItsLimitIsAccepted() throws Exception {
        Product product = complete(content());

        admin.edit(product, form -> {
                    form.put("name", "ế".repeat(300))
                            .put("slug", unique("s").concat("a".repeat(200)).substring(0, 200))
                            .put("summary", "ế".repeat(5_000))
                            .put("descriptionHtml", "ế".repeat(200_000))
                            .put("seoTitle", "ế".repeat(300))
                            .put("seoDescription", "ế".repeat(1_000));
                    fill(
                            form.putArray("specifications"),
                            100,
                            i -> specification(i).put("label", "ế".repeat(200)).put("value", "ế".repeat(2_000)));
                    fill(form.putArray("media"), 50, i -> picture(i).put("alt", "ế".repeat(300)));
                    fill(form.putArray("documents"), 20, i -> document(i).put("name", "ế".repeat(300)));
                    fill(
                            form.putArray("variants"),
                            100,
                            i -> variant(null).put("name", "ế".repeat(300)).put("sku", "ế".repeat(100)));
                })
                .andExpect(status().isOk());

        assertThat(storedContent(product).variants()).hasSize(100);
    }

    /** A client that forgets a member must not empty it: this replaces the whole product. */
    @ParameterizedTest
    @ValueSource(
            strings = {
                "brandId",
                "primaryCategoryId",
                "categoryIds",
                "summary",
                "descriptionHtml",
                "specifications",
                "media",
                "documents",
                "seoTitle",
                "seoDescription",
                "status"
            })
    void aMemberThatIsLeftOutIsNotTakenForEmpty(String member) throws Exception {
        Product product = complete(content());

        admin.edit(product, form -> form.remove(member)).andExpect(status().isBadRequest());

        assertUntouched(product);
    }

    @Test
    void valuesThatMakeNoSenseAreRefused() throws Exception {
        Product product = complete(content());

        expectProblem(
                admin.edit(
                        product, form -> form.putArray("media").add(picture(1).put("url", "http://cdn.oks.vn/a.jpg"))),
                400,
                "catalog.invalid-product");
        expectProblem(
                admin.edit(
                        product,
                        form -> form.putArray("documents").add(document(1).put("url", "javascript:alert(1)"))),
                400,
                "catalog.invalid-product");
        expectProblem(
                admin.edit(
                        product,
                        form -> ((ObjectNode) form.at("/variants/0"))
                                .putObject("price")
                                .put("amount", "0")
                                .put("currency", "VND")),
                400,
                "catalog.invalid-product");
        expectProblem(admin.edit(product, form -> form.put("status", "ARCHIVED")), 400, "platform.malformed-request");
        expectProblem(
                mvc.perform(put(AdminProductClient.PRODUCTS + "not-an-id")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}")
                        .header(HttpHeaders.IF_MATCH, "\"0\"")
                        .with(admin.signedIn("catalog:write"))
                        .with(csrf())),
                400,
                "platform.malformed-request");

        assertUntouched(product);
    }

    @Test
    void aBodyThatIsTooLargeIsRefused() throws Exception {
        Product product = complete(content());

        expectProblem(
                admin.edit(product, form -> form.put("descriptionHtml", "a".repeat(2 * 1024 * 1024))),
                413,
                "platform.content-too-large");

        assertUntouched(product);
    }

    private <T> T stored(Supplier<T> action) {
        return Objects.requireNonNull(new TransactionTemplate(transactions).execute(status -> action.get()));
    }

    private Product complete(ContentBuilder content) {
        return stored(() -> data.complete(content));
    }

    private ProductContent storedContent(Product product) {
        return products.findById(product.id()).orElseThrow().content();
    }

    /** Neither the product nor its slug has changed, and nobody was told that it had. */
    private void assertUntouched(Product product) {
        Product stored = products.findById(product.id()).orElseThrow();
        assertThat(stored.version()).isZero();
        assertThat(stored.content()).isEqualTo(product.content());
        assertThat(routes.find(slug(product)).orElseThrow().moved()).isFalse();
        assertThat(changes(product)).isEmpty();
        assertThat(audit(product)).isEmpty();
    }

    private List<Change> changes(Product product) {
        return events.stream(ProductsChanged.class)
                .flatMap(event -> event.changes().stream())
                .filter(change -> change.productId().equals(product.id().value()))
                .toList();
    }

    private Change lastChange(Product product, int expectedCount) {
        List<Change> changes = changes(product);
        assertThat(changes).hasSize(expectedCount);
        return changes.getLast();
    }

    private List<AuditLogRecord> audit(Product product) {
        return dsl.selectFrom(AUDIT_LOG)
                .where(AUDIT_LOG.ENTITY_ID.eq(product.id().value().toString()))
                .fetch();
    }

    private static ResultActions expectProblem(ResultActions response, int status, String code) throws Exception {
        return response.andExpect(status().is(status))
                .andExpect(header().string(HttpHeaders.CONTENT_TYPE, "application/problem+json"))
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
                .andExpect(jsonPath("$.code").value(code));
    }

    private static String body(ResultActions response) throws Exception {
        return response.andReturn().getResponse().getContentAsString();
    }

    private static void fill(ArrayNode array, int size, IntFunction<? extends JsonNode> element) {
        IntStream.range(0, size).forEach(i -> array.add(element.apply(i)));
    }

    private static ObjectNode object() {
        return JsonMapper.shared().createObjectNode();
    }

    private static ObjectNode specification(int number) {
        return object().put("label", "Label " + number).put("value", "Value");
    }

    private static ObjectNode picture(int number) {
        return object().put("url", "https://cdn.oks.vn/" + number + ".jpg")
                .putNull("alt")
                .putNull("width")
                .putNull("height");
    }

    private static ObjectNode document(int number) {
        return object().put("name", "Document " + number).put("url", "https://cdn.oks.vn/" + number + ".pdf");
    }

    private static ObjectNode variant(@Nullable UUID id) {
        return object().put("id", id == null ? null : id.toString())
                .putNull("name")
                .putNull("sku")
                .putNull("price")
                .put("priceVisible", true);
    }

    private static String slug(Product product) {
        return product.content().slug();
    }

    private static UUID variantId(Product product, int index) {
        return product.content().variants().get(index).id().value();
    }
}
