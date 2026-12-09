package co.fixgo.access.client;

/**
 * Port to notification-service for the account verification email (RF1.1). Its contract is still to be
 * agreed with that service's owner.
 */
public interface VerificationEmailSender {

    /** @throws co.fixgo.access.exception.ExternalServiceException if the email cannot be requested */
    void send(VerificationEmail email);

    /** The link is a credential: it never appears in toString(). */
    record VerificationEmail(String recipient, String link) {

        @Override
        public String toString() {
            return "VerificationEmail[recipient=" + recipient + "]";
        }
    }
}
