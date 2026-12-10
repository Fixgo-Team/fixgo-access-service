package co.fixgo.access.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * The initial administrator (RF1.3, decision V11): created at startup from the environment, because a SQL migration
 * cannot carry a password nor create the user in the identity provider. All blank means "do not seed". The password
 * is a credential: environment only, never in the repository, and hidden from {@link #toString()}.
 *
 * @param email email of the administrator (it is also the login)
 * @param password initial password; change it after the first login and remove the variable
 * @param username username (3-50 characters, no inner spaces)
 * @param documentType CC, CE or PASSPORT
 * @param documentNumber document number
 * @param birthDate ISO date (yyyy-MM-dd); the administrator must be of legal age (RN-10)
 */
@ConfigurationProperties(prefix = "fixgo.admin-seed")
public record AdminSeedProperties(String email, String password, String username, String documentType,
                                  String documentNumber, String birthDate) {

    /** True when nothing is configured: the seeding is simply off. */
    public boolean isEmpty() {
        return isBlank(email) && isBlank(password) && isBlank(username) && isBlank(documentType)
            && isBlank(documentNumber) && isBlank(birthDate);
    }

    /** Names of the variables that are missing while others are set (a half-configured administrator). */
    public java.util.List<String> missing() {
        java.util.List<String> out = new java.util.ArrayList<>();
        addIfBlank(out, email, "ADMIN_SEED_EMAIL");
        addIfBlank(out, password, "ADMIN_SEED_PASSWORD");
        addIfBlank(out, username, "ADMIN_SEED_USERNAME");
        addIfBlank(out, documentType, "ADMIN_SEED_DOCUMENT_TYPE");
        addIfBlank(out, documentNumber, "ADMIN_SEED_DOCUMENT_NUMBER");
        addIfBlank(out, birthDate, "ADMIN_SEED_BIRTH_DATE");
        return out;
    }

    private static void addIfBlank(java.util.List<String> out, String value, String name) {
        if (isBlank(value)) {
            out.add(name);
        }
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }

    @Override
    public String toString() {
        return "AdminSeedProperties[email=***, password=***, username=***, document=***, birthDate=***]";
    }
}
