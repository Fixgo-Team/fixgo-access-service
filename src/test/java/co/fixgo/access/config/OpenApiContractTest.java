package co.fixgo.access.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.ArrayList;
import java.util.List;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.MockMvc;

/** OpenAPI contract checks (RNF-24). Needs MySQL running, like the other context tests. */
@SpringBootTest(properties = {"springdoc.api-docs.enabled=true", "springdoc.swagger-ui.enabled=true"})
@AutoConfigureMockMvc
class OpenApiContractTest {

    @Autowired
    MockMvc mvc;

    @Test
    void contractIsPublicAndDeclaresSchemasAndBearerAuth() throws Exception {
        mvc.perform(get("/v3/api-docs"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.openapi").value(org.hamcrest.Matchers.startsWith("3.")))
            .andExpect(jsonPath("$.info.title").value("FixGo Access Service"))
            .andExpect(jsonPath("$.components.securitySchemes.bearerAuth.scheme").value("bearer"))
            .andExpect(jsonPath("$.components.schemas.RegisterRequest").exists())
            .andExpect(jsonPath("$.components.schemas.LoginRequest").exists())
            .andExpect(jsonPath("$.components.schemas.LoginResponse").exists())
            .andExpect(jsonPath("$.components.schemas.AccountResponse").exists())
            .andExpect(jsonPath("$.components.schemas.ErrorResponse.properties.code").exists());
    }

    @Test
    void registerOperationIsDocumentedPublicAndListsItsErrors() throws Exception {
        String json = mvc.perform(get("/v3/api-docs")).andReturn().getResponse().getContentAsString();
        JsonNode op = JsonMapper.builder().build().readTree(json).path("paths").path("/auth/register").path("post");

        assertThat(op.isMissingNode()).isFalse();
        assertThat(op.path("summary").asString()).isNotBlank();
        List<String> codes = new ArrayList<>();
        op.path("responses").propertyNames().forEach(codes::add);
        assertThat(codes).contains("201", "400", "409", "422", "503");
        // Public: the operation overrides the global bearer requirement with an empty list.
        assertThat(op.path("security").isArray()).isTrue();
        assertThat(op.path("security").size()).isZero();
        assertThat(op.path("requestBody").path("content").path("application/json").path("schema").path("$ref")
            .asString()).endsWith("/RegisterRequest");
        assertThat(op.path("responses").path("400").path("content").has("application/problem+json")).isTrue();
    }

    @Test
    void loginOperationIsDocumentedPublicAndListsItsErrors() throws Exception {
        String json = mvc.perform(get("/v3/api-docs")).andReturn().getResponse().getContentAsString();
        JsonNode doc = JsonMapper.builder().build().readTree(json);
        JsonNode op = doc.path("paths").path("/auth/login").path("post");

        assertThat(op.path("summary").asString()).isNotBlank();
        List<String> codes = new ArrayList<>();
        op.path("responses").propertyNames().forEach(codes::add);
        assertThat(codes).contains("200", "400", "401", "403", "429", "503");
        assertThat(op.path("security").isArray()).isTrue();
        assertThat(op.path("security").size()).isZero();
        assertThat(op.path("requestBody").path("content").path("application/json").path("schema").path("$ref")
            .asString()).endsWith("/LoginRequest");
        assertThat(doc.path("components").path("schemas").path("LoginRequest").path("properties").path("password")
            .path("writeOnly").asBoolean()).isTrue();
    }

    @Test
    void passwordIsWriteOnlyInTheContract() throws Exception {
        String json = mvc.perform(get("/v3/api-docs")).andReturn().getResponse().getContentAsString();
        JsonNode schema = JsonMapper.builder().build().readTree(json).path("components").path("schemas")
            .path("RegisterRequest");

        assertThat(schema.path("properties").path("password").path("writeOnly").asBoolean()).isTrue();
    }

    /**
     * Structural check of the OpenAPI 3 document (no 3.x-compatible validator library exists for
     * swagger-core 3): required top-level fields and every $ref resolves inside the document.
     */
    @Test
    void contractIsStructurallyValidAndAllReferencesResolve() throws Exception {
        String json = mvc.perform(get("/v3/api-docs")).andReturn().getResponse().getContentAsString();
        JsonNode doc = JsonMapper.builder().build().readTree(json);

        assertThat(doc.path("openapi").asString()).startsWith("3.");
        assertThat(doc.path("info").path("title").asString()).isNotBlank();
        assertThat(doc.path("info").path("version").asString()).isNotBlank();
        assertThat(doc.has("paths") || doc.has("components")).isTrue();

        List<String> broken = new ArrayList<>();
        collectBrokenRefs(doc, doc, broken);
        assertThat(broken).isEmpty();
    }

    private static void collectBrokenRefs(JsonNode root, JsonNode node, List<String> broken) {
        if (node.isObject()) {
            JsonNode ref = node.get("$ref");
            if (ref != null && ref.isString()) {
                String pointer = ref.asString();
                if (!pointer.startsWith("#/") || root.at(pointer.substring(1)).isMissingNode()) {
                    broken.add(pointer);
                }
            }
            node.forEach(child -> collectBrokenRefs(root, child, broken));
        } else if (node.isArray()) {
            node.forEach(child -> collectBrokenRefs(root, child, broken));
        }
    }

    @Test
    void passwordAndTokensAreMarkedWriteOnlyAndReadOnly() throws Exception {
        mvc.perform(get("/v3/api-docs"))
            .andExpect(jsonPath("$.components.schemas.RegisterRequest.properties.password.writeOnly").value(true))
            .andExpect(jsonPath("$.components.schemas.LoginResponse.properties.accessToken.readOnly").value(true));
    }

    @Test
    void swaggerUiIsPublic() throws Exception {
        mvc.perform(get("/swagger-ui/index.html")).andExpect(status().isOk());
    }

    @Test
    void privateRoutesStillNeedAuthentication() throws Exception {
        mvc.perform(get("/api/anything"))
            .andExpect(status().isUnauthorized())
            .andExpect(jsonPath("$.code").value("UNAUTHORIZED"));
    }
}
