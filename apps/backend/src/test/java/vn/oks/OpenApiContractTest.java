package vn.oks;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.fail;
import static org.springframework.boot.test.context.SpringBootTest.WebEnvironment.RANDOM_PORT;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.web.client.RestClient;
import tools.jackson.core.util.DefaultIndenter;
import tools.jackson.core.util.DefaultPrettyPrinter;
import tools.jackson.core.util.Separators;
import tools.jackson.core.util.Separators.Spacing;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectWriter;
import tools.jackson.databind.SerializationFeature;
import tools.jackson.databind.json.JsonMapper;

/**
 * The API the application describes at {@code /v3/api-docs} against the file the TypeScript client is generated from.
 * <p>
 * The file is committed, so a change to an endpoint shows up in the same pull request as a change to the contract of
 * the frontends. A real server on a random port, started without the {@code fixtures} profile: the test controllers are
 * not part of the API.
 */
@SpringBootTest(
        webEnvironment = RANDOM_PORT,
        // A fixed management port would make parallel test JVMs compete for it.
        properties = "management.server.port=0")
@ActiveProfiles("api")
@Import(TestcontainersConfiguration.class)
class OpenApiContractTest {

    /** Maven runs the tests in {@code apps/backend}. */
    private static final Path COMMITTED = Path.of("../packages/api-client/openapi.json");

    /** Set with {@code -Doks.openapi.update=true} to write the file instead of comparing with it. */
    private static final String UPDATE_FLAG = "oks.openapi.update";

    private static final List<String> PROBLEM_STATUSES =
            List.of("400", "401", "403", "404", "409", "412", "422", "428", "429", "500", "503");

    private static final List<String> IDENTITY_PATHS = List.of(
            "/api/v1/auth/login",
            "/api/v1/auth/me",
            "/api/v1/auth/password",
            "/api/v1/auth/logout",
            "/api/v1/auth/csrf");

    private static final JsonMapper JSON = JsonMapper.builder().build();

    /** Keys in order, two spaces of indentation, one element a line: the same text for the same API on every machine. */
    private static final ObjectWriter CANONICAL = canonicalWriter();

    @LocalServerPort
    private int port;

    @Test
    void committedContractMatchesTheApplication() throws IOException {
        String current = canonical(apiDocs());

        if (Boolean.getBoolean(UPDATE_FLAG)) {
            Files.createDirectories(COMMITTED.toAbsolutePath().getParent());
            Files.writeString(COMMITTED, current, StandardCharsets.UTF_8);
            return;
        }

        // Both sides go through the same writer: line endings or indentation that an editor changed are no change of
        // the contract.
        String committed = Files.exists(COMMITTED) ? canonical(Files.readString(COMMITTED)) : "";
        if (!current.equals(committed)) {
            fail("The API differs from " + COMMITTED + ".\n"
                    + "If the change is meant, regenerate the contract and commit it with the client:\n"
                    + "Run: $MVN test -Dtest=OpenApiContractTest -D" + UPDATE_FLAG + "=true");
        }
    }

    @Test
    void namesTheApi() {
        JsonNode info = JSON.readTree(apiDocs()).path("info");

        assertThat(info.path("title").asString()).isEqualTo("OKS Platform API");
        assertThat(info.path("version").asString()).isEqualTo("v1");
    }

    @Test
    void describesTheIdentityEndpoints() {
        JsonNode paths = JSON.readTree(apiDocs()).path("paths");

        assertThat(paths.propertyNames()).containsAll(IDENTITY_PATHS);
        assertThat(paths.path("/api/v1/auth/login").has("post")).isTrue();
        assertThat(paths.path("/api/v1/auth/password").has("post")).isTrue();
        assertThat(paths.path("/api/v1/auth/logout").has("post")).isTrue();
        assertThat(paths.path("/api/v1/auth/me").has("get")).isTrue();
        assertThat(paths.path("/api/v1/auth/csrf").has("get")).isTrue();
    }

    @Test
    void leavesOutTheTestFixtures() {
        JsonNode paths = JSON.readTree(apiDocs()).path("paths");

        assertThat(paths.propertyNames()).noneMatch(path -> path.contains("_fixtures"));
    }

    @Test
    void doesNotNameTheHostItWasFetchedFrom() {
        // The address of the test server changes with every run; a server entry holding it would make the file differ.
        JsonNode servers = JSON.readTree(apiDocs()).path("servers");

        assertThat(servers.valueStream().map(server -> server.path("url").asString()))
                .noneMatch(url -> url.contains("localhost") || url.contains("127.0.0.1"));
    }

    @Test
    void everyOperationDocumentsTheProblemResponses() {
        JsonNode root = JSON.readTree(apiDocs());
        List<String> gaps = new ArrayList<>();
        root.path("paths")
                .properties()
                .forEach(path -> path.getValue().properties().forEach(operation -> {
                    JsonNode responses = operation.getValue().path("responses");
                    for (String status : PROBLEM_STATUSES) {
                        String schema = responses
                                .path(status)
                                .path("content")
                                .path("application/problem+json")
                                .path("schema")
                                .path("$ref")
                                .asString("");
                        if (!schema.equals("#/components/schemas/Problem")) {
                            gaps.add(operation.getKey().toUpperCase() + " " + path.getKey() + " " + status);
                        }
                    }
                }));

        assertThat(gaps).isEmpty();
    }

    @Test
    void problemSchemaHasTheMembersOfAnErrorResponse() {
        JsonNode schemas = JSON.readTree(apiDocs()).path("components").path("schemas");
        JsonNode problem = schemas.path("Problem");

        assertThat(problem.path("properties").propertyNames())
                .containsExactlyInAnyOrder(
                        "type", "title", "status", "detail", "instance", "code", "traceId", "errors");
        assertThat(problem.path("required").valueStream().map(JsonNode::asString))
                .containsExactlyInAnyOrder("type", "title", "status", "detail", "code");
        assertThat(problem.path("properties")
                        .path("errors")
                        .path("items")
                        .path("$ref")
                        .asString())
                .isEqualTo("#/components/schemas/InvalidField");
        assertThat(schemas.path("InvalidField").path("properties").propertyNames())
                .containsExactlyInAnyOrder("field", "code", "message");
    }

    @Test
    void successResponsesAreJson() {
        // A response that springdoc cannot tell the type of is described for "*/*", and the client then has no type to
        // use.
        List<String> unspecific = new ArrayList<>();
        JSON.readTree(apiDocs())
                .path("paths")
                .properties()
                .forEach(path -> path.getValue()
                        .properties()
                        .forEach(operation -> operation
                                .getValue()
                                .path("responses")
                                .properties()
                                .forEach(response -> response.getValue()
                                        .path("content")
                                        .propertyNames()
                                        .forEach(mediaType -> {
                                            if (mediaType.equals("*/*")) {
                                                unspecific.add(
                                                        operation.getKey().toUpperCase() + " " + path.getKey() + " "
                                                                + response.getKey());
                                            }
                                        }))));

        assertThat(unspecific).isEmpty();
    }

    @Test
    void responseBodiesPromiseEveryMember() {
        // The server never leaves a member of a response out. Where the schema does not say so, the TypeScript client
        // types every member as possibly missing. Mark the member of the record with
        // @Schema(requiredMode = Schema.RequiredMode.REQUIRED).
        List<String> optional = new ArrayList<>();
        JSON.readTree(apiDocs()).path("components").path("schemas").properties().stream()
                .filter(schema -> schema.getKey().endsWith("Response"))
                .forEach(schema -> {
                    List<String> required = schema.getValue()
                            .path("required")
                            .valueStream()
                            .map(JsonNode::asString)
                            .toList();
                    schema.getValue().path("properties").propertyNames().stream()
                            .filter(member -> !required.contains(member))
                            .forEach(member -> optional.add(schema.getKey() + "." + member));
                });

        assertThat(optional).isEmpty();
    }

    /** As a number it would lose digits in JavaScript, and the server sends a string. */
    @Test
    void anAmountOfMoneyIsAString() {
        JsonNode money =
                JSON.readTree(apiDocs()).path("components").path("schemas").path("Money");

        assertThat(money.path("properties").path("amount").path("type").asString())
                .isEqualTo("string");
        assertThat(money.path("required").valueStream().map(JsonNode::asString))
                .containsExactlyInAnyOrder("amount", "currency");
    }

    /** Required only says that the member is there. A client also has to know which ones can be null, and which cannot. */
    @Test
    void membersThatCanBeNullSaySo() {
        JsonNode schemas = JSON.readTree(apiDocs()).path("components").path("schemas");

        assertThat(nullableMembers(schemas.path("ProductResponse")))
                .containsExactlyInAnyOrder(
                        "brand", "primaryCategoryId", "summary", "descriptionHtml", "seoTitle", "seoDescription");
        assertThat(nullableMembers(schemas.path("VariantResponse"))).containsExactlyInAnyOrder("name", "sku", "price");
        assertThat(nullableMembers(schemas.path("ImageResponse")))
                .containsExactlyInAnyOrder("alt", "width", "height", "fallbackUrl");
        assertThat(nullableMembers(schemas.path("ProductCardResponse")))
                .containsExactlyInAnyOrder("brandName", "sku", "price", "image");
        assertThat(nullableMembers(schemas.path("CategoryResponse")))
                .containsExactlyInAnyOrder("seoTitle", "seoDescription");
    }

    /** The server reads both as text to refuse what is no page number; the client is to know what they are. */
    @Test
    void aListSaysWhichPagesAndOrdersThereAre() {
        JsonNode paths = JSON.readTree(apiDocs()).path("paths");

        for (String path : List.of("/api/v1/products", "/api/v1/categories/{slug}/products")) {
            JsonNode parameters = paths.path(path).path("get").path("parameters");
            JsonNode page = querySchema(parameters, "page");
            JsonNode sort = querySchema(parameters, "sort");

            assertThat(page.path("type").asString()).isEqualTo("integer");
            assertThat(page.path("maximum").asInt()).isEqualTo(9999);
            assertThat(sort.path("enum").valueStream().map(JsonNode::asString))
                    .containsExactly("newest", "name-asc", "name-desc");
        }
    }

    /** The parameter is a type of ours, which springdoc would describe as a query parameter with the name of its member. */
    @Test
    void anEditSendsTheEntityTagInAHeader() {
        JsonNode parameters = JSON.readTree(apiDocs())
                .path("paths")
                .path("/api/v1/admin/products/{id}")
                .path("put")
                .path("parameters");

        assertThat(parameters
                        .valueStream()
                        .map(parameter -> "%s %s %s"
                                .formatted(
                                        parameter.path("in").asString(),
                                        parameter.path("name").asString(),
                                        parameter.path("required").asBoolean())))
                .containsExactlyInAnyOrder("path id true", "header If-Match true");
    }

    /** The server refuses a request that leaves a member out, null or not: the client has to be told of each one. */
    @Test
    void anEditHasToHaveEveryMember() {
        JsonNode schemas = JSON.readTree(apiDocs()).path("components").path("schemas");

        for (String name : List.of(
                "UpdateProductRequest", "SpecificationRequest", "VariantRequest", "ImageRequest", "DocumentRequest")) {
            JsonNode schema = schemas.path(name);
            assertThat(schema.path("required").valueStream().map(JsonNode::asString))
                    .as(name)
                    .isNotEmpty()
                    .containsExactlyInAnyOrderElementsOf(
                            schema.path("properties").propertyNames());
        }
        assertThat(nullableMembers(schemas.path("UpdateProductRequest")))
                .containsExactlyInAnyOrder(
                        "brandId", "primaryCategoryId", "summary", "descriptionHtml", "seoTitle", "seoDescription");
        assertThat(nullableMembers(schemas.path("VariantRequest")))
                .containsExactlyInAnyOrder("id", "name", "sku", "price");
        assertThat(nullableMembers(schemas.path("ImageRequest"))).containsExactlyInAnyOrder("alt", "width", "height");
    }

    private static JsonNode querySchema(JsonNode parameters, String name) {
        return parameters
                .valueStream()
                .filter(parameter -> parameter.path("in").asString().equals("query"))
                .filter(parameter -> parameter.path("name").asString().equals(name))
                .findFirst()
                .orElseThrow()
                .path("schema");
    }

    /** Those with the type null, on their own or as an alternative to a schema. */
    private static List<String> nullableMembers(JsonNode schema) {
        return schema.path("properties").properties().stream()
                .filter(member -> member.getValue().findValues("type").stream()
                        .flatMap(type -> type.isArray() ? type.valueStream() : Stream.of(type))
                        .anyMatch(type -> type.asString().equals("null")))
                .map(Map.Entry::getKey)
                .toList();
    }

    private String apiDocs() {
        String body = RestClient.create("http://localhost:" + port)
                .get()
                .uri("/v3/api-docs")
                .retrieve()
                .body(String.class);
        assertThat(body).isNotBlank();
        return Objects.requireNonNull(body);
    }

    private static String canonical(String json) {
        Object tree = JSON.readValue(json, Object.class);
        return CANONICAL.writeValueAsString(tree) + "\n";
    }

    private static ObjectWriter canonicalWriter() {
        DefaultIndenter indent = new DefaultIndenter("  ", "\n");
        // "key": value, and {} or [] for an empty one: how every JSON formatter prints it.
        Separators separators = Separators.createDefaultInstance()
                .withObjectNameValueSpacing(Spacing.AFTER)
                .withObjectEmptySeparator("")
                .withArrayEmptySeparator("");
        DefaultPrettyPrinter printer =
                new DefaultPrettyPrinter(separators).withObjectIndenter(indent).withArrayIndenter(indent);
        return JsonMapper.builder()
                // The object is read into maps, and a map is written in the order of its keys.
                .enable(SerializationFeature.ORDER_MAP_ENTRIES_BY_KEYS, SerializationFeature.INDENT_OUTPUT)
                .defaultPrettyPrinter(printer)
                .build()
                .writer();
    }
}
