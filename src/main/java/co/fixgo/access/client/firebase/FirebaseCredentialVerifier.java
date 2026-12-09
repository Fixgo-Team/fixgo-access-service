package co.fixgo.access.client.firebase;

import co.fixgo.access.client.CredentialVerifier;
import co.fixgo.access.exception.ExternalServiceException;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Login against Firebase Authentication through the Identity Toolkit REST API (RF1.2, RNF-18): the client apps never
 * sign in to Firebase directly. Only a rejection of the credentials gives an empty result; a provider that fails,
 * throttles or rejects the project key is an {@link ExternalServiceException}, so it is not counted as a failed login.
 *
 * <p>The web API key travels in the query string, as the API requires, so the request URL is a credential: nothing here
 * logs it, nor the message of an HTTP exception that would quote it. Tokens never reach a log either.
 */
public class FirebaseCredentialVerifier implements CredentialVerifier {

    private static final Logger log = LoggerFactory.getLogger(FirebaseCredentialVerifier.class);
    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final String SIGN_IN = "/v1/accounts:signInWithPassword";

    /** What the provider answers when the email or the password are wrong, or the user is disabled. */
    private static final Set<String> REJECTED = Set.of("INVALID_PASSWORD", "EMAIL_NOT_FOUND",
        "INVALID_LOGIN_CREDENTIALS", "USER_DISABLED", "INVALID_EMAIL", "MISSING_PASSWORD");

    private final RestClient client;
    private final String apiKey;

    public FirebaseCredentialVerifier(RestClient client, String apiKey) {
        this.client = client;
        this.apiKey = apiKey;
    }

    @Override
    public Optional<IdentitySession> verify(String email, String password) {
        try {
            return client.post()
                .uri(uri -> uri.path(SIGN_IN).queryParam("key", apiKey).build())
                .contentType(MediaType.APPLICATION_JSON)
                .body(Map.of("email", email, "password", password, "returnSecureToken", true))
                .exchange((request, response) -> read(response.getStatusCode(),
                    response.getBody().readAllBytes()));
        } catch (RestClientException e) {
            // The message of these exceptions quotes the URL, which carries the key: only the class is logged.
            log.warn("Identity provider login call failed: {}", e.getClass().getSimpleName());
            throw new ExternalServiceException("Identity provider is unavailable");
        }
    }

    private Optional<IdentitySession> read(HttpStatusCode status, byte[] body) {
        JsonNode json = parse(body);
        if (status.is2xxSuccessful()) {
            return Optional.of(session(json));
        }
        String reason = errorReason(json);
        if (status.value() == 400 && REJECTED.contains(reason)) {
            return Optional.empty();
        }
        // Includes TOO_MANY_ATTEMPTS_TRY_LATER (Firebase's own throttle) and an invalid project key.
        log.warn("Identity provider rejected the login call with status {} ({})", status.value(),
            reason.isEmpty() ? "no reason" : reason);
        throw new ExternalServiceException("Identity provider is unavailable");
    }

    private static IdentitySession session(JsonNode json) {
        String uid = text(json, "localId");
        String idToken = text(json, "idToken");
        String refreshToken = text(json, "refreshToken");
        if (uid.isEmpty() || idToken.isEmpty() || refreshToken.isEmpty()) {
            throw malformed();
        }
        try {
            long expiresIn = Long.parseLong(text(json, "expiresIn"));
            return new IdentitySession(uid, idToken, refreshToken, expiresIn, emailVerified(idToken));
        } catch (NumberFormatException e) {
            throw malformed();
        }
    }

    /** The sign-in answer does not say it, but the ID token carries the claim (it comes straight from the provider). */
    private static boolean emailVerified(String idToken) {
        String[] parts = idToken.split("\\.");
        if (parts.length < 2) {
            throw malformed();
        }
        try {
            JsonNode claims = JSON.readTree(Base64.getUrlDecoder().decode(parts[1].getBytes(StandardCharsets.UTF_8)));
            return claims.path("email_verified").asBoolean(false);
        } catch (RuntimeException e) {
            throw malformed();
        }
    }

    private static String errorReason(JsonNode json) {
        // "INVALID_PASSWORD" or "WEAK_PASSWORD : explanation": the reason is the first token.
        String message = json.path("error").path("message").asString("");
        int separator = message.indexOf(' ');
        return separator < 0 ? message : message.substring(0, separator);
    }

    private static JsonNode parse(byte[] body) {
        try {
            return body.length == 0 ? JSON.createObjectNode() : JSON.readTree(body);
        } catch (RuntimeException e) {
            return JSON.createObjectNode();
        }
    }

    private static String text(JsonNode json, String field) {
        return json.path(field).asString("");
    }

    private static ExternalServiceException malformed() {
        log.warn("Identity provider answered the login call with an unexpected body");
        return new ExternalServiceException("Identity provider is unavailable");
    }
}
