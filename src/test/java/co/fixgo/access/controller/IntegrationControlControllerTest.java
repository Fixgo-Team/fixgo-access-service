package co.fixgo.access.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import co.fixgo.access.client.fake.FakeIdentityProvider;
import co.fixgo.access.client.fake.FakeVerificationEmailSender;
import co.fixgo.access.exception.ExternalServiceException;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

/** The control endpoints exist only with the "integration" profile. */
class IntegrationControlControllerTest {

    @Nested
    @SpringBootTest
    @AutoConfigureMockMvc
    @ActiveProfiles("integration")
    class WithTheProfile {

        @Autowired MockMvc mvc;
        @Autowired FakeIdentityProvider identity;
        @Autowired FakeVerificationEmailSender emails;

        @Test
        void stateIsPublicAndShowsCountsAndRecipientsOnly() throws Exception {
            identity.createUser("state-" + System.nanoTime() + "@example.com", "claveSegura1");
            emails.send(new co.fixgo.access.client.VerificationEmailSender.VerificationEmail(
                "to@example.com", "https://secret-link"));

            mvc.perform(get("/test-support/state"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.identityUsers").isNumber())
                .andExpect(jsonPath("$.emailRecipients").value(org.hamcrest.Matchers.hasItem("to@example.com")))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.content()
                    .string(org.hamcrest.Matchers.not(org.hamcrest.Matchers.containsString("secret-link"))));
        }

        @Test
        void failNextArmsTheFakeOnce() throws Exception {
            mvc.perform(post("/test-support/fail-next/notification")).andExpect(status().isNoContent());

            org.assertj.core.api.Assertions.assertThatThrownBy(() -> emails.send(
                new co.fixgo.access.client.VerificationEmailSender.VerificationEmail("a@example.com", "l")))
                .isInstanceOf(ExternalServiceException.class);
            emails.send(new co.fixgo.access.client.VerificationEmailSender.VerificationEmail("a@example.com", "l"));
            assertThat(emails.sent()).isNotEmpty();

            mvc.perform(post("/test-support/fail-next/identity")).andExpect(status().isNoContent());
            org.assertj.core.api.Assertions.assertThatThrownBy(() -> identity.createUser("x@example.com", "p"))
                .isInstanceOf(ExternalServiceException.class);
        }

        @Test
        void anUnknownIntegrationIsA404() throws Exception {
            mvc.perform(post("/test-support/fail-next/banana")).andExpect(status().isNotFound());
        }
    }

    @Nested
    @SpringBootTest
    @AutoConfigureMockMvc
    class WithoutTheProfile {

        @Autowired MockMvc mvc;
        @Autowired org.springframework.context.ApplicationContext context;

        @Test
        void noTestSupportBeanExists() {
            assertThat(context.getBeanNamesForType(IntegrationControlController.class)).isEmpty();
            assertThat(context.getBeanNamesForType(co.fixgo.access.config.IntegrationSecurityConfig.class)).isEmpty();
        }

        @Test
        void theEndpointsAreNotReachable() throws Exception {
            mvc.perform(get("/test-support/state")).andExpect(status().isUnauthorized());
            mvc.perform(post("/test-support/fail-next/identity")).andExpect(status().isUnauthorized());
        }
    }
}
