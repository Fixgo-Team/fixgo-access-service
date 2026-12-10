package co.fixgo.access.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Settings of the Firebase Authentication adapter. They come only from the environment (FIREBASE_PROJECT_ID,
 * FIREBASE_CREDENTIALS_FILE, FIREBASE_VERIFICATION_CONTINUE_URL). The credentials are a path to a file kept outside
 * the repository, never the content, and nothing here shows in logs or toString().
 *
 * @param projectId Firebase project
 * @param credentialsFile path to the service-account JSON; blank means Application Default Credentials
 * @param verificationContinueUrl where the verification link sends the user back to; blank means the project default
 * @param webApiKey web API key of the project, needed by the login REST call (it is a credential: environment only)
 * @param authEmulatorHost host:port of the Firebase Authentication emulator (development and tests); blank for the
 *     real service
 */
@ConfigurationProperties(prefix = "fixgo.firebase")
public record FirebaseProperties(String projectId, String credentialsFile, String verificationContinueUrl,
                                 String webApiKey, String authEmulatorHost) {

    /** @throws IllegalStateException if the project is not configured (fail fast when the real adapter is used) */
    public String requireProjectId() {
        if (projectId == null || projectId.isBlank()) {
            throw new IllegalStateException("FIREBASE_PROJECT_ID is not set");
        }
        return projectId;
    }

    /** @throws IllegalStateException if the key is not configured (fail fast when the real login is used) */
    public String requireWebApiKey() {
        if (webApiKey == null || webApiKey.isBlank()) {
            throw new IllegalStateException("FIREBASE_WEB_API_KEY is not set");
        }
        return webApiKey;
    }

    /** Identity Toolkit REST endpoint: the emulator when one is configured, the real service otherwise. */
    public String identityToolkitBaseUrl() {
        if (authEmulatorHost == null || authEmulatorHost.isBlank()) {
            return "https://identitytoolkit.googleapis.com";
        }
        return "http://" + authEmulatorHost + "/identitytoolkit.googleapis.com";
    }

    /** True when the Authentication emulator is configured (same variable the Admin SDK reads from the environment). */
    public boolean hasAuthEmulator() {
        return authEmulatorHost != null && !authEmulatorHost.isBlank();
    }

    public boolean hasCredentialsFile() {
        return credentialsFile != null && !credentialsFile.isBlank();
    }

    public boolean hasVerificationContinueUrl() {
        return verificationContinueUrl != null && !verificationContinueUrl.isBlank();
    }

    @Override
    public String toString() {
        return "FirebaseProperties[projectId=" + projectId + ", credentialsFile=***, verificationContinueUrl=***, webApiKey=***]";
    }
}
