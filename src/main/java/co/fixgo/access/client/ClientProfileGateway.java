package co.fixgo.access.client;

/** Port to client-service ({@code POST /internal/clients}, RF1.1). */
public interface ClientProfileGateway {

    /**
     * @throws co.fixgo.access.exception.ConflictException if the account already has a profile
     * @throws co.fixgo.access.exception.ExternalServiceOutcomeUnknownException if client-service did not answer
     *         (timeout, connection lost): the profile may still be created later
     * @throws co.fixgo.access.exception.ExternalServiceException if client-service refused or failed
     */
    void createProfile(NewClientProfile profile);

    /**
     * Compensation: removes a profile created by this registration. The call is idempotent. {@code NOT_FOUND}
     * is only "there is no profile right now": after a creation whose outcome is unknown it does not prove
     * that none will appear later.
     *
     * @throws co.fixgo.access.exception.ExternalServiceException if client-service fails or times out
     */
    DeleteResult deleteProfile(long accountId);

    enum DeleteResult { DELETED, NOT_FOUND }

    /** phone is personal data: it never appears in toString(). */
    record NewClientProfile(long accountId, String fullName, String phone) {

        @Override
        public String toString() {
            return "NewClientProfile[accountId=" + accountId + "]";
        }
    }
}
