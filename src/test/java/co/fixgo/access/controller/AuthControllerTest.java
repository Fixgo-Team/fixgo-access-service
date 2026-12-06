package co.fixgo.access.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import co.fixgo.access.client.fake.FakeClientProfileGateway;
import co.fixgo.access.client.fake.FakeIdentityProvider;
import co.fixgo.access.client.fake.FakeVerificationEmailSender;
import co.fixgo.access.exception.ExternalServiceException;
import co.fixgo.access.repository.AccountRepository;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

/**
 * POST /auth/register through the real HTTP layer, with the in-memory fakes and the development MySQL.
 * Each test uses unique data and rolls back; failure audit records commit on purpose (insert-only table).
 */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class AuthControllerTest {

    @Autowired MockMvc mvc;
    @Autowired AccountRepository accounts;
    @Autowired FakeIdentityProvider identity;
    @Autowired FakeClientProfileGateway clientProfiles;
    @Autowired FakeVerificationEmailSender emails;

    private static String unique() {
        return UUID.randomUUID().toString().replace("-", "").substring(0, 12);
    }

    private static String json(String email, String username, String document) {
        return json("Ana Perez", "3001234567", email, username, "claveSegura1", document, "1990-05-20", true);
    }

    private static String json(String name, String phone, String email, String username, String password,
                               String document, String birth, boolean accepted) {
        return """
            {"fullName":"%s","phone":"%s","email":"%s","username":"%s","password":"%s",
             "documentType":"CC","documentNumber":"%s","birthDate":"%s",
             "acceptDataPolicy":%s,"policyVersion":"1.0"}""".formatted(name, phone, email, username, password,
            document, birth, accepted);
    }

    private org.springframework.test.web.servlet.ResultActions register(String body) throws Exception {
        return mvc.perform(post("/auth/register").contentType(MediaType.APPLICATION_JSON).content(body));
    }

    @Test
    void registersWithoutAnyCredentialAndReturnsOnlyTheSmallResponse() throws Exception {
        String id = unique();
        int profilesBefore = clientProfiles.size();
        int emailsBefore = emails.sent().size();

        register(json("t" + id + "@example.com", "u" + id, id))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.id").isNumber())
            .andExpect(jsonPath("$.email").value("t" + id + "@example.com"))
            .andExpect(jsonPath("$.username").value("u" + id))
            .andExpect(jsonPath("$.status").value("PENDING_VERIFICATION"))
            .andExpect(content().string(org.hamcrest.Matchers.not(org.hamcrest.Matchers.containsString("claveSegura1"))))
            .andExpect(content().string(org.hamcrest.Matchers.not(org.hamcrest.Matchers.containsString("3001234567"))))
            .andExpect(jsonPath("$.phone").doesNotExist())
            .andExpect(jsonPath("$.documentNumber").doesNotExist());

        assertThat(accounts.findByEmail("t" + id + "@example.com")).isPresent();
        assertThat(clientProfiles.size()).isEqualTo(profilesBefore + 1);
        assertThat(emails.sent()).hasSize(emailsBefore + 1);
    }

    @Test
    void textFieldsWithSurroundingSpacesAreAccepted() throws Exception {
        String id = unique();

        register(json("  Ana Perez ", " 3001234567 ", "  T" + id + "@Example.com ", "  u" + id + " ",
            "claveSegura1", " " + id + " ", "1990-05-20", true))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.email").value("t" + id + "@example.com"))
            .andExpect(jsonPath("$.username").value("u" + id));
    }

    @Test
    void invalidFieldsAreA400ListedByField() throws Exception {
        register(json("", "3001234567", "not-an-email", "ab", "short", "1", "1990-05-20", false))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
            .andExpect(jsonPath("$.errors[*].field").value(org.hamcrest.Matchers.hasItems(
                "fullName", "email", "username", "password", "acceptDataPolicy")));
    }

    @Test
    void aTarjetaDeIdentidadIsRejected() throws Exception {
        String id = unique();
        register(json("t" + id + "@example.com", "u" + id, id).replace("\"CC\"", "\"TI\""))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.errors[0].field").value("documentType"));
    }

    @Test
    void malformedJsonIsA400() throws Exception {
        register("{not json").andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("BAD_REQUEST"));
    }

    @Test
    void aSecondRegistrationWithTheSameEmailIsA409() throws Exception {
        String id = unique();
        register(json("t" + id + "@example.com", "u" + id, id)).andExpect(status().isCreated());

        register(json("T" + id + "@example.com", "x" + id, "9" + id))
            .andExpect(status().isConflict())
            .andExpect(jsonPath("$.code").value("CONFLICT"))
            .andExpect(jsonPath("$.detail").value("Email already registered"));
    }

    @Test
    void aMinorIsA422() throws Exception {
        String id = unique();
        register(json("Ana Perez", "3001234567", "t" + id + "@example.com", "u" + id, "claveSegura1", id,
            java.time.LocalDate.now().minusYears(10).toString(), true))
            .andExpect(status().isUnprocessableEntity())
            .andExpect(jsonPath("$.code").value("BUSINESS_RULE_VIOLATION"));
    }

    @Test
    void whenTheIdentityProviderFailsTheAnswerIsA503WithoutInternalDetails() throws Exception {
        String id = unique();
        identity.failNextCallWith(new ExternalServiceException("firebase stack trace secret"));

        register(json("t" + id + "@example.com", "u" + id, id))
            .andExpect(status().isServiceUnavailable())
            .andExpect(jsonPath("$.code").value("SERVICE_UNAVAILABLE"));

        assertThat(accounts.findByEmail("t" + id + "@example.com")).isEmpty();
    }

    @Test
    void whenClientServiceFailsNothingStaysBehindAndTheUserCanRetry() throws Exception {
        String id = unique();
        int identityBefore = identity.size();
        clientProfiles.failNextCallWith(new ExternalServiceException("client-service is unavailable"));

        register(json("t" + id + "@example.com", "u" + id, id)).andExpect(status().isServiceUnavailable());

        assertThat(accounts.findByEmail("t" + id + "@example.com")).isEmpty();
        assertThat(identity.size()).isEqualTo(identityBefore);

        register(json("t" + id + "@example.com", "u" + id, id)).andExpect(status().isCreated());
    }

    @Test
    void onlyPostIsPublic() throws Exception {
        mvc.perform(get("/auth/register")).andExpect(status().isUnauthorized());
    }
}
