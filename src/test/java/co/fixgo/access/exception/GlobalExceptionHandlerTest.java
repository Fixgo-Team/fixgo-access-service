package co.fixgo.access.exception;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@WebMvcTest(controllers = GlobalExceptionHandlerTest.ThrowingController.class)
@Import({GlobalExceptionHandler.class, co.fixgo.access.config.SecurityConfig.class,
    GlobalExceptionHandlerTest.ThrowingController.class})
class GlobalExceptionHandlerTest {

    @RestController
    static class ThrowingController {
        record Body(@NotBlank String name) { }
        record DocBody(co.fixgo.access.model.DocumentType documentType) { }

        @GetMapping("/t/notfound") void notFound() { throw new ResourceNotFoundException("Account not found"); }
        @GetMapping("/t/rule") void rule() { throw new BusinessRuleException("You must be of legal age to register"); }
        @PostMapping("/t/doc") void doc(@RequestBody DocBody body) { }
        @GetMapping("/t/conflict") void conflict() { throw new ConflictException("Email already registered"); }
        @GetMapping("/t/limit") void limit() { throw new TooManyRequestsException("Too many attempts"); }
        @GetMapping("/t/external") void external() { throw new ExternalServiceException("notification-service timed out"); }
        @GetMapping("/t/denied") void denied() { throw new AccessDeniedException("secret internal reason"); }
        @GetMapping("/t/boom") void boom() { throw new IllegalStateException("db password is hunter2"); }
        @GetMapping("/t/number") void number(@RequestParam int n) { }
        @PostMapping("/t/body") void body(@Valid @RequestBody Body body) { }
    }

    @Autowired
    MockMvc mvc;

    /** The security configuration needs the port that checks the token; no request here carries one. */
    @org.springframework.test.context.bean.override.mockito.MockitoBean
    co.fixgo.access.client.TokenVerifier tokenVerifier;

    @Test
    @WithMockUser(roles = "USER")
    void anAuthenticatedUserWithoutOneOfTheThreeRolesIsRefused() throws Exception {
        mvc.perform(get("/t/notfound")).andExpect(status().isForbidden())
            .andExpect(jsonPath("$.code").value("FORBIDDEN"));
    }

    @Test
    @WithMockUser(roles = "CLIENT")
    void businessExceptionsKeepTheirStatusAndCode() throws Exception {
        mvc.perform(get("/t/notfound")).andExpect(status().isNotFound())
            .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
            .andExpect(jsonPath("$.code").value("NOT_FOUND"))
            .andExpect(jsonPath("$.detail").value("Account not found"))
            .andExpect(jsonPath("$.instance").value("/t/notfound"))
            .andExpect(jsonPath("$.timestamp").exists());
        mvc.perform(get("/t/conflict")).andExpect(status().isConflict())
            .andExpect(jsonPath("$.code").value("CONFLICT"));
        mvc.perform(get("/t/limit")).andExpect(status().isTooManyRequests())
            .andExpect(jsonPath("$.code").value("TOO_MANY_REQUESTS"));
        mvc.perform(get("/t/external")).andExpect(status().isServiceUnavailable())
            .andExpect(jsonPath("$.code").value("SERVICE_UNAVAILABLE"));
    }

    @Test
    @WithMockUser(roles = "CLIENT")
    void invalidBodyListsTheFailingFields() throws Exception {
        mvc.perform(post("/t/body").contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"\"}"))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
            .andExpect(jsonPath("$.errors[0].field").value("name"));
    }

    @Test
    @WithMockUser(roles = "CLIENT")
    void unreadableJsonAndWrongTypesAreBadRequests() throws Exception {
        mvc.perform(post("/t/body").contentType(MediaType.APPLICATION_JSON).content("{not json"))
            .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("BAD_REQUEST"));
        mvc.perform(get("/t/number").param("n", "abc"))
            .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("BAD_REQUEST"));
    }

    @Test
    @WithMockUser(roles = "CLIENT")
    void accessDeniedIs403WithoutLeakingTheReason() throws Exception {
        mvc.perform(get("/t/denied")).andExpect(status().isForbidden())
            .andExpect(jsonPath("$.code").value("FORBIDDEN"))
            .andExpect(content().string(org.hamcrest.Matchers.not(org.hamcrest.Matchers.containsString("secret"))));
    }

    @Test
    @WithMockUser(roles = "CLIENT")
    void unexpectedErrorsAre500WithoutLeakingDetails() throws Exception {
        mvc.perform(get("/t/boom")).andExpect(status().isInternalServerError())
            .andExpect(jsonPath("$.code").value("INTERNAL_ERROR"))
            .andExpect(content().string(org.hamcrest.Matchers.not(org.hamcrest.Matchers.containsString("hunter2"))));
    }

    @Test
    @WithMockUser(roles = "CLIENT")
    void unsupportedMethodKeepsItsStatusInOurFormat() throws Exception {
        mvc.perform(post("/t/notfound")).andExpect(status().isMethodNotAllowed())
            .andExpect(jsonPath("$.code").value("BAD_REQUEST"));
    }

    @Test
    @WithMockUser(roles = "CLIENT")
    void businessRuleViolationIs422() throws Exception {
        mvc.perform(get("/t/rule")).andExpect(status().isUnprocessableEntity())
            .andExpect(jsonPath("$.code").value("BUSINESS_RULE_VIOLATION"))
            .andExpect(jsonPath("$.detail").value("You must be of legal age to register"));
    }

    @Test
    @WithMockUser(roles = "CLIENT")
    void tarjetaDeIdentidadAndOtherUnknownDocumentTypesAreRejectedWithAClearMessage() throws Exception {
        mvc.perform(post("/t/doc").contentType(MediaType.APPLICATION_JSON).content("{\"documentType\":\"TI\"}"))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
            .andExpect(jsonPath("$.errors[0].field").value("documentType"))
            .andExpect(jsonPath("$.errors[0].message").value(org.hamcrest.Matchers.containsString("tarjeta de identidad")));
        mvc.perform(post("/t/doc").contentType(MediaType.APPLICATION_JSON).content("{\"documentType\":\"CC\"}"))
            .andExpect(status().isOk());
    }

    @Test
    @WithMockUser(roles = "CLIENT")
    void otherUnreadableBodiesKeepTheGenericBadRequest() throws Exception {
        mvc.perform(post("/t/doc").contentType(MediaType.APPLICATION_JSON).content("{not json"))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value("BAD_REQUEST"));
    }

    @Test
    void missingTokenReturns401InTheStandardFormat() throws Exception {
        mvc.perform(get("/t/notfound")).andExpect(status().isUnauthorized())
            .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
            .andExpect(jsonPath("$.code").value("UNAUTHORIZED"));
    }
}
