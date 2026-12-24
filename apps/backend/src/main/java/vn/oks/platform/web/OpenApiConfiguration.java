package vn.oks.platform.web;

import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.Operation;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.media.ArraySchema;
import io.swagger.v3.oas.models.media.Content;
import io.swagger.v3.oas.models.media.IntegerSchema;
import io.swagger.v3.oas.models.media.MediaType;
import io.swagger.v3.oas.models.media.ObjectSchema;
import io.swagger.v3.oas.models.media.Schema;
import io.swagger.v3.oas.models.media.StringSchema;
import io.swagger.v3.oas.models.parameters.HeaderParameter;
import io.swagger.v3.oas.models.responses.ApiResponse;
import io.swagger.v3.oas.models.responses.ApiResponses;
import io.swagger.v3.oas.models.servers.Server;
import java.util.List;
import org.springdoc.core.customizers.OpenApiCustomizer;
import org.springdoc.core.customizers.ParameterCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import vn.oks.platform.web.http.IfMatch;
import vn.oks.shared.money.Money;

/**
 * How the API describes itself at {@code /v3/api-docs}, which is also the source of {@code @oks/api-client} (see
 * {@code OpenApiContractTest}).
 * <p>
 * Every operation can answer with an error of the shape {@code ProblemResponses} writes, whichever controller it
 * belongs to: the controllers only throw, and the advice and the filters write the answer. So the errors are described
 * once, here, instead of on every endpoint.
 */
@Configuration(proxyBeanMethods = false)
class OpenApiConfiguration {

    private static final String PROBLEM = "Problem";
    private static final String INVALID_FIELD = "InvalidField";
    private static final String MONEY = Money.class.getSimpleName();
    private static final String SCHEMAS = "#/components/schemas/";

    /** The statuses the spec lists for errors (7.3). Others, such as 405 and 415, keep the same shape. */
    private static final List<HttpStatus> PROBLEM_STATUSES = List.of(
            HttpStatus.BAD_REQUEST,
            HttpStatus.UNAUTHORIZED,
            HttpStatus.FORBIDDEN,
            HttpStatus.NOT_FOUND,
            HttpStatus.CONFLICT,
            HttpStatus.PRECONDITION_FAILED,
            HttpStatus.UNPROCESSABLE_CONTENT,
            HttpStatus.PRECONDITION_REQUIRED,
            HttpStatus.TOO_MANY_REQUESTS,
            HttpStatus.INTERNAL_SERVER_ERROR,
            HttpStatus.SERVICE_UNAVAILABLE);

    @Bean
    OpenAPI oksOpenApi() {
        return new OpenAPI()
                // "v1" is the version of the API, the one in the path; the version of the build is no part of the
                // contract.
                .info(new Info().title("OKS Platform API").version("v1"))
                // Relative to wherever the document was fetched from. Left to springdoc, the entry would hold the
                // address of the request, and the committed file would differ on every machine.
                .addServersItem(new Server().url("/"));
    }

    @Bean
    OpenApiCustomizer errorResponsesCustomizer() {
        return OpenApiConfiguration::describeProblems;
    }

    /** Takes the place of what springdoc derives from the record: the JSON is written by a serializer it does not know. */
    @Bean
    OpenApiCustomizer moneySchemaCustomizer() {
        return openApi -> {
            Components components = openApi.getComponents();
            if (components != null
                    && components.getSchemas() != null
                    && components.getSchemas().containsKey(MONEY)) {
                components.addSchemas(MONEY, moneySchema());
            }
        };
    }

    /** {@link IfMatch} is read from a header, which springdoc cannot see: it would describe a query parameter. */
    @Bean
    ParameterCustomizer ifMatchCustomizer() {
        return (parameter, method) -> method.getParameterType() == IfMatch.class
                ? new HeaderParameter()
                        .name(HttpHeaders.IF_MATCH)
                        .required(true)
                        .description("The ETag of the resource as the client has read it, quotes included.")
                        .schema(new StringSchema())
                : parameter;
    }

    private static Schema<?> moneySchema() {
        return new ObjectSchema()
                .addProperty(
                        "amount",
                        new StringSchema()
                                .description(
                                        "Plain decimal number. A string, because a JSON number loses digits in JavaScript."))
                .addProperty("currency", new StringSchema().description("ISO 4217 code."))
                .required(List.of("amount", "currency"));
    }

    private static void describeProblems(OpenAPI openApi) {
        Components components = openApi.getComponents();
        if (components == null) {
            components = new Components();
            openApi.setComponents(components);
        }
        components.addSchemas(INVALID_FIELD, invalidFieldSchema());
        components.addSchemas(PROBLEM, problemSchema());

        if (openApi.getPaths() == null) {
            return;
        }
        openApi.getPaths().values().forEach(path -> path.readOperations().forEach(OpenApiConfiguration::addProblems));
    }

    /** What a response of an error holds; the members are those of {@code ProblemResponses} and the advice. */
    private static Schema<?> problemSchema() {
        return new ObjectSchema()
                .description(
                        "An error, as RFC 9457 describes it. Clients tell errors apart by code, not by title or detail.")
                .addProperty("type", new StringSchema().format("uri").description("urn:oks:error:<code>"))
                .addProperty("title", new StringSchema().description("Short English summary of the kind of error."))
                .addProperty("status", new IntegerSchema().format("int32").description("The HTTP status."))
                .addProperty("detail", new StringSchema().description("English explanation for developers."))
                .addProperty(
                        "instance", new StringSchema().format("uri").description("Path of the request that failed."))
                .addProperty(
                        "code",
                        new StringSchema()
                                .description(
                                        "Stable name of the error, <module>.<name> in kebab case. The frontends translate by it."))
                .addProperty(
                        "traceId",
                        new StringSchema().description("Finds the request in the traces and logs, when there is one."))
                .addProperty(
                        "errors",
                        new ArraySchema()
                                .items(new Schema<>().$ref(SCHEMAS + INVALID_FIELD))
                                .description(
                                        "The fields that failed validation, for the code platform.validation-failed."))
                .required(List.of("type", "title", "status", "detail", "code"));
    }

    private static Schema<?> invalidFieldSchema() {
        return new ObjectSchema()
                .description("One value of the request that was refused.")
                .addProperty(
                        "field", new StringSchema().description("Name of the field; empty for the request as a whole."))
                .addProperty("code", new StringSchema().description("Name of the constraint, such as NotBlank."))
                .addProperty("message", new StringSchema().description("English explanation."))
                .required(List.of("field", "code", "message"));
    }

    /** Adds the response of an error unless the operation describes that status itself. */
    private static void addProblems(Operation operation) {
        ApiResponses responses = operation.getResponses();
        if (responses == null) {
            responses = new ApiResponses();
            operation.setResponses(responses);
        }
        for (HttpStatus status : PROBLEM_STATUSES) {
            responses.computeIfAbsent(Integer.toString(status.value()), key -> problemResponse(status));
        }
    }

    private static ApiResponse problemResponse(HttpStatus status) {
        MediaType problem = new MediaType().schema(new Schema<>().$ref(SCHEMAS + PROBLEM));
        return new ApiResponse()
                .description(status.getReasonPhrase())
                .content(new Content()
                        .addMediaType(org.springframework.http.MediaType.APPLICATION_PROBLEM_JSON_VALUE, problem));
    }
}
