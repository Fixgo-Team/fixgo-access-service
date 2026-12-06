package co.fixgo.access.client;

/** Port to client-service ({@code POST /internal/clients}, RF1.1). */
public interface ClientProfileGateway {

    /**
     * @throws co.fixgo.access.exception.ConflictException if the account already has a profile
     * @throws co.fixgo.access.exception.ExternalServiceException if client-service fails or times out
     */
    void createProfile(NewClientProfile profile);

    /** Compensation: removes a profile created by this registration. Unknown accounts are not an error. */
    void deleteProfile(long accountId);

    /** phone is personal data: it never appears in toString(). */
    record NewClientProfile(long accountId, String fullName, String phone) {

        @Override
        public String toString() {
            return "NewClientProfile[accountId=" + accountId + "]";
        }
    }
}
