package co.fixgo.access.config;

import co.fixgo.access.client.CredentialVerifier;
import co.fixgo.access.client.firebase.FirebaseCredentialVerifier;
import com.google.auth.oauth2.AccessToken;
import com.google.auth.oauth2.GoogleCredentials;
import com.google.firebase.FirebaseApp;
import com.google.firebase.FirebaseOptions;
import com.google.firebase.auth.FirebaseAuth;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.net.http.HttpClient;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

/**
 * Firebase Admin SDK, used when the identity integration is in real mode. The connect and read timeouts come from
 * fixgo.external.* (RNF-12). The SDK does not retry Authentication calls, so a call fails after that wait.
 */
@Configuration
@ConditionalOnIntegration(port = "identity", mode = "real")
public class FirebaseConfig {

    /** A named app, so that it does not collide with a default app of the process. */
    static final String APP_NAME = "fixgo-access";

    @Bean(destroyMethod = "delete")
    FirebaseApp firebaseApp(FirebaseProperties properties, ExternalCallProperties timeouts) {
        FirebaseOptions options = FirebaseOptions.builder()
            .setProjectId(properties.requireProjectId())
            .setCredentials(credentials(properties))
            .setConnectTimeout(Math.toIntExact(timeouts.connectTimeout().toMillis()))
            .setReadTimeout(Math.toIntExact(timeouts.readTimeout().toMillis()))
            .build();
        return FirebaseApp.initializeApp(options, APP_NAME);
    }

    @Bean
    FirebaseAuth firebaseAuth(FirebaseApp app) {
        return FirebaseAuth.getInstance(app);
    }

    /** Login through the Identity Toolkit REST API (RF1.2). Needs the web API key; same timeouts as the SDK. */
    @Bean
    CredentialVerifier credentialVerifier(FirebaseProperties properties, ExternalCallProperties timeouts) {
        return new FirebaseCredentialVerifier(identityToolkitClient(properties, timeouts),
            properties.requireWebApiKey());
    }

    public static RestClient identityToolkitClient(FirebaseProperties properties, ExternalCallProperties timeouts) {
        HttpClient httpClient = HttpClient.newBuilder().connectTimeout(timeouts.connectTimeout()).build();
        JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(httpClient);
        factory.setReadTimeout(timeouts.readTimeout());
        return RestClient.builder().baseUrl(properties.identityToolkitBaseUrl()).requestFactory(factory).build();
    }

    /**
     * With the Authentication emulator (tests and local runs only: FIREBASE_AUTH_EMULATOR_HOST is never set in
     * production) the emulator ignores credentials, so a placeholder token is used and no real account is needed.
     * Otherwise: the service-account file when one is configured, else Application Default Credentials.
     */
    static GoogleCredentials credentials(FirebaseProperties properties) {
        if (properties.hasAuthEmulator()) {
            return GoogleCredentials.create(new AccessToken("owner", null));
        }
        try {
            if (!properties.hasCredentialsFile()) {
                return GoogleCredentials.getApplicationDefault();
            }
            try (InputStream in = new FileInputStream(properties.credentialsFile())) {
                return GoogleCredentials.fromStream(in);
            }
        } catch (IOException e) {
            // The message of the cause may quote the file: only the kind of error is reported.
            throw new UncheckedIOException("Cannot load the Firebase credentials (FIREBASE_CREDENTIALS_FILE): "
                + e.getClass().getSimpleName(), new IOException(e.getClass().getSimpleName()));
        }
    }
}
