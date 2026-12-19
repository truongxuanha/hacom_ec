package vn.oks.platform.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.matchesPattern;
import static org.hamcrest.Matchers.not;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import vn.oks.TestcontainersConfiguration;

/** Every error of the HTTP API is an RFC 9457 problem with the same members. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles({"api", "fixtures"})
@Import(TestcontainersConfiguration.class)
@ExtendWith(OutputCaptureExtension.class)
class ProblemDetailsTests {

    private static final String VALIDATE = "/api/v1/admin/_fixtures/errors/validate";

    @Autowired
    private MockMvc mvc;

    @Test
    void domainExceptionBecomesProblem() throws Exception {
        mvc.perform(get("/api/v1/_fixtures/errors/domain"))
                .andExpect(status().isConflict())
                .andExpect(content().contentType("application/problem+json"))
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.type").value("urn:oks:error:platform.conflict"))
                .andExpect(jsonPath("$.title").value("Conflict"))
                .andExpect(jsonPath("$.status").value(409))
                .andExpect(jsonPath("$.code").value("platform.conflict"))
                .andExpect(jsonPath("$.detail").value("Fixture conflict"))
                .andExpect(jsonPath("$.instance").value("/api/v1/_fixtures/errors/domain"))
                .andExpect(jsonPath("$.traceId").value(matchesPattern("[0-9a-f]{32}")))
                .andExpect(jsonPath("$.errors").doesNotExist());
    }

    @Test
    void validationErrorsListFields() throws Exception {
        mvc.perform(json(VALIDATE, "{\"name\":\"\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentType("application/problem+json"))
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.code").value("platform.validation-failed"))
                .andExpect(jsonPath("$.errors[0].field").value("name"))
                .andExpect(jsonPath("$.errors[0].code").value("NotBlank"))
                .andExpect(jsonPath("$.errors[0].message").value("must not be blank"));
    }

    /** title, detail and messages are for developers and always English; the frontend translates by code. */
    @Test
    void validationMessagesAreEnglishWhateverTheClientPrefers() throws Exception {
        mvc.perform(json(VALIDATE, "{\"name\":\"\"}").header("Accept-Language", "fr"))
                .andExpect(jsonPath("$.errors[0].message").value("must not be blank"));
    }

    @Test
    void parameterValidationErrorsListParametersAndBodyFields() throws Exception {
        mvc.perform(json(VALIDATE + "-parameters?page-size=0", "{\"name\":\"\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("platform.validation-failed"))
                .andExpect(jsonPath("$.errors[*].field").value(contains("name", "page-size")))
                .andExpect(jsonPath("$.errors[*].code").value(contains("NotBlank", "Min")));
    }

    @Test
    void listElementErrorsSayWhichElement() throws Exception {
        mvc.perform(json(VALIDATE + "-list", "[{\"name\":\"a\"},{\"name\":\"\"}]"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("platform.validation-failed"))
                .andExpect(jsonPath("$.errors[*].field").value(contains("[1].name")));
    }

    /** Spring's message for a failed conversion names Java classes and exceptions. */
    @Test
    void conversionErrorsDoNotNameJavaTypes() throws Exception {
        mvc.perform(get("/api/v1/_fixtures/errors/filter?count=abc"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("platform.validation-failed"))
                .andExpect(jsonPath("$.errors[0].field").value("count"))
                .andExpect(jsonPath("$.errors[0].code").value("typeMismatch"))
                .andExpect(jsonPath("$.errors[0].message").value("Invalid value"))
                .andExpect(content().string(not(containsString("java."))));
    }

    @Test
    void malformedJsonIsBadRequest() throws Exception {
        mvc.perform(json(VALIDATE, "{"))
                .andExpect(status().isBadRequest())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.code").value("platform.malformed-request"))
                .andExpect(jsonPath("$.detail").value("The request body is missing or cannot be read."))
                .andExpect(jsonPath("$.errors").doesNotExist());
    }

    @Test
    void unexpectedErrorsHideInternals(CapturedOutput out) throws Exception {
        mvc.perform(get("/api/v1/_fixtures/errors/boom"))
                .andExpect(status().isInternalServerError())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.code").value("platform.internal-error"))
                .andExpect(jsonPath("$.detail").value("An unexpected error occurred."))
                .andExpect(content().string(not(containsString("secret internals"))))
                .andExpect(content().string(not(containsString("IllegalStateException"))));

        // The details go to the log, with the stack trace.
        assertThat(out.getOut())
                .contains("ERROR")
                .contains("java.lang.IllegalStateException: secret internals")
                .contains("at vn.oks.fixtures.ErrorFixtureController.boom");
    }

    @Test
    void unknownRouteIsProblem404() throws Exception {
        mvc.perform(get("/api/v1/_fixtures/nope"))
                .andExpect(status().isNotFound())
                .andExpect(content().contentType("application/problem+json"))
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.code").value("platform.not-found"))
                .andExpect(jsonPath("$.instance").value("/api/v1/_fixtures/nope"));
    }

    /** Errors raised by Spring MVC itself keep their status and headers and get the same members as ours. */
    @Test
    void frameworkErrorsKeepTheirStatus() throws Exception {
        expectProblem(mvc.perform(get(VALIDATE).with(user("t"))), 405, "platform.malformed-request")
                .andExpect(header().string("Allow", "POST"));
        expectProblem(
                mvc.perform(post(VALIDATE)
                        .contentType(MediaType.TEXT_PLAIN)
                        .content("x")
                        .with(csrf())
                        .with(user("t"))),
                415,
                "platform.malformed-request");
        expectProblem(mvc.perform(get("/api/v1/_fixtures/errors/status?code=abc")), 400, "platform.malformed-request");
    }

    @Test
    void responseStatusExceptionsMapToPlatformCodes(CapturedOutput out) throws Exception {
        expectProblem(mvc.perform(get("/api/v1/_fixtures/errors/status?code=429")), 429, "platform.rate-limited");
        expectProblem(mvc.perform(get("/api/v1/_fixtures/errors/status?code=502")), 502, "platform.internal-error")
                .andExpect(jsonPath("$.detail").value("An unexpected error occurred."));
        assertThat(out.getOut()).contains("ResponseStatusException");
    }

    /** A catch-all handler must not turn a refused access into a 500. */
    @Test
    void securityExceptionsReachTheSecurityFilterChain() throws Exception {
        mvc.perform(get("/api/v1/_fixtures/errors/denied").with(user("t"))).andExpect(status().isForbidden());
    }

    @Test
    void errorsStayProblemJsonWhenTheClientAsksForSomethingElse() throws Exception {
        mvc.perform(get("/api/v1/_fixtures/errors/domain").accept(MediaType.TEXT_HTML))
                .andExpect(status().isConflict())
                .andExpect(content().contentType("application/problem+json"));
    }

    private static ResultActions expectProblem(ResultActions result, int status, String code) throws Exception {
        return result.andExpect(status().is(status))
                .andExpect(content().contentType("application/problem+json"))
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.type").value("urn:oks:error:" + code))
                .andExpect(jsonPath("$.code").value(code))
                .andExpect(jsonPath("$.status").value(status))
                .andExpect(jsonPath("$.traceId").exists());
    }

    private static MockHttpServletRequestBuilder json(String url, String body) {
        return post(url)
                .contentType(MediaType.APPLICATION_JSON)
                .content(body)
                .with(csrf())
                .with(user("t"));
    }
}
