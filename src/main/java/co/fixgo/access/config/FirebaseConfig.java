package co.fixgo.access.config;

import com.google.auth.oauth2.GoogleCredentials;
import com.google.firebase.FirebaseApp;
import com.google.firebase.FirebaseOptions;
import com.google.firebase.auth.FirebaseAuth;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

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

    /** The service-account file when one is configured, otherwise Application Default Credentials. */
    static GoogleCredentials credentials(FirebaseProperties properties) {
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
