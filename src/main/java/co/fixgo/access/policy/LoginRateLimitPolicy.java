package co.fixgo.access.policy;

import java.time.Duration;
import java.time.Instant;
import org.springframework.stereotype.Component;

/** RNF-18: at most 10 login attempts per IP every 5 minutes; the 11th is refused. */
@Component
public class LoginRateLimitPolicy {

    static final int MAX_ATTEMPTS = 10;
    static final Duration WINDOW = Duration.ofMinutes(5);

    /** Attempts made after this instant count. */
    public Instant windowStart(Instant now) {
        return now.minus(WINDOW);
    }

    /** @param attemptsInWindow attempts of the IP in the window, including the one being judged */
    public boolean allows(long attemptsInWindow) {
        return attemptsInWindow <= MAX_ATTEMPTS;
    }
}
