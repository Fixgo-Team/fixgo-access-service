package co.fixgo.access.service;

/** Undo of step 5 of the registration: removes the client profile that this registration may have created. */
public interface ProfileCleanup {

    /**
     * Deletes the profile of a registration that is being undone. When it cannot be settled here, the account id is
     * queued for the periodic reconciliation and the exception tells the caller the step is not undone yet.
     *
     * @param creationOutcomeUnknown true if the creation call got no answer: a 404 then proves nothing and the
     *                               delete is retried, because the create may commit after the first delete
     * @throws co.fixgo.access.exception.ExternalServiceException if it could not be settled in this request
     */
    void undo(long accountId, boolean creationOutcomeUnknown);
}
