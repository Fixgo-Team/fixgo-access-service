package co.fixgo.access.client.fake;

import co.fixgo.access.client.VerificationEmailSender;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import co.fixgo.access.config.ConditionalOnIntegration;
import org.springframework.stereotype.Component;

/**
 * Keeps the emails in memory instead of sending them. It does not log the link (it is a credential).
 * Active only when the notification integration is in fake mode.
 */
@Component
@ConditionalOnIntegration(port = "notification", mode = "fake")
public class FakeVerificationEmailSender implements VerificationEmailSender {

    private final List<VerificationEmail> sent = new CopyOnWriteArrayList<>();
    private final FailureInjection failure = new FailureInjection();

    @Override
    public void send(VerificationEmail email) {
        failure.throwIfArmed();
        sent.add(email);
    }

    public List<VerificationEmail> sent() {
        return List.copyOf(sent);
    }

    public void failNextCallWith(RuntimeException exception) {
        failure.failNextCallWith(exception);
    }
}
