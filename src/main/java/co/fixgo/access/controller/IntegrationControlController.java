package co.fixgo.access.controller;

import co.fixgo.access.client.fake.FakeIdentityProvider;
import co.fixgo.access.client.fake.FakeVerificationEmailSender;
import co.fixgo.access.client.VerificationEmailSender;
import co.fixgo.access.exception.ExternalServiceException;
import java.util.List;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

/**
 * Lets the Docker Compose integration test see and break the in-memory fakes from outside the container.
 * It exists only with the Spring profile {@code integration} (never in production) and only exposes
 * counts and recipients, never links, passwords or personal data beyond the test email address.
 */
@RestController
@RequestMapping("/test-support")
@Profile("integration")
public class IntegrationControlController {

    private final ObjectProvider<FakeIdentityProvider> identity;
    private final ObjectProvider<FakeVerificationEmailSender> emails;

    public IntegrationControlController(ObjectProvider<FakeIdentityProvider> identity,
                                        ObjectProvider<FakeVerificationEmailSender> emails) {
        this.identity = identity;
        this.emails = emails;
    }

    public record State(int identityUsers, List<String> emailRecipients) {
    }

    @GetMapping("/state")
    public State state() {
        FakeIdentityProvider idp = identity.getIfAvailable();
        FakeVerificationEmailSender sender = emails.getIfAvailable();
        return new State(
            idp == null ? 0 : idp.size(),
            sender == null ? List.of() : sender.sent().stream()
                .map(VerificationEmailSender.VerificationEmail::recipient).toList());
    }

    /** Arms the next call of the given fake (identity or notification) to fail once. */
    @PostMapping("/fail-next/{integration}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void failNext(@PathVariable String integration) {
        switch (integration) {
            case "identity" -> require(identity.getIfAvailable(), integration)
                .failNextCallWith(new ExternalServiceException("injected failure"));
            case "notification" -> require(emails.getIfAvailable(), integration)
                .failNextCallWith(new ExternalServiceException("injected failure"));
            default -> throw new ResponseStatusException(HttpStatus.NOT_FOUND, "unknown integration");
        }
    }

    private static <T> T require(T fake, String name) {
        if (fake == null) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, name + " is not in fake mode");
        }
        return fake;
    }
}
