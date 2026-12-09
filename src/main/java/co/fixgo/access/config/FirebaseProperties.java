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
 */
@ConfigurationProperties(prefix = "fixgo.firebase")
public record FirebaseProperties(String projectId, String credentialsFile, String verificationContinueUrl) {

    /** @throws IllegalStateException if the project is not configured (fail fast when the real adapter is used) */
    public String requireProjectId() {
        if (projectId == null || projectId.isBlank()) {
            throw new IllegalStateException("FIREBASE_PROJECT_ID is not set");
        }
        return projectId;
    }

    public boolean hasCredentialsFile() {
        return credentialsFile != null && !credentialsFile.isBlank();
    }

    public boolean hasVerificationContinueUrl() {
        return verificationContinueUrl != null && !verificationContinueUrl.isBlank();
    }

    @Override
    public String toString() {
        return "FirebaseProperties[projectId=" + projectId + ", credentialsFile=***, verificationContinueUrl=***]";
    }
}
