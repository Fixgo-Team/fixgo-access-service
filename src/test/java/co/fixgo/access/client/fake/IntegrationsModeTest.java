package co.fixgo.access.client.fake;

import static org.assertj.core.api.Assertions.assertThat;

import co.fixgo.access.client.ClientProfileGateway;
import co.fixgo.access.client.IdentityProvider;
import co.fixgo.access.client.VerificationEmailSender;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

/** The fakes must never be active by accident (for example in production). */
class IntegrationsModeTest {

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
        .withUserConfiguration(FakeIdentityProvider.class, FakeClientProfileGateway.class,
            FakeVerificationEmailSender.class);

    @Test
    void fakesAreOffWhenTheModeIsMissingOrReal() {
        runner.run(ctx -> assertThat(ctx).doesNotHaveBean(IdentityProvider.class));
        runner.withPropertyValues("fixgo.integrations.mode=real").run(ctx -> assertThat(ctx)
            .doesNotHaveBean(IdentityProvider.class)
            .doesNotHaveBean(ClientProfileGateway.class)
            .doesNotHaveBean(VerificationEmailSender.class));
    }

    @Test
    void fakesAreOnOnlyInFakeMode() {
        runner.withPropertyValues("fixgo.integrations.mode=fake").run(ctx -> assertThat(ctx)
            .hasSingleBean(IdentityProvider.class)
            .hasSingleBean(ClientProfileGateway.class)
            .hasSingleBean(VerificationEmailSender.class));
    }
}
