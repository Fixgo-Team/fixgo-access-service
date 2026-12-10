package co.fixgo.access.service;

import co.fixgo.access.dto.AdministratorResponse;
import co.fixgo.access.dto.CreateAdministratorRequest;

/** Creation of administrator accounts by an administrator (RF1.3). */
public interface AdministratorService {

    /**
     * @param request the new administrator
     * @param actorUid identity-provider id of the administrator who asks
     * @param ip caller IP for the audit record (may be null)
     * @throws org.springframework.security.access.AccessDeniedException the actor is not an active administrator
     * @throws co.fixgo.access.exception.BusinessRuleException the new administrator is not of legal age (RN-10)
     * @throws co.fixgo.access.exception.ConflictException email, username or administrator document already used
     * @throws co.fixgo.access.exception.ExternalServiceException the identity provider failed
     */
    AdministratorResponse create(CreateAdministratorRequest request, String actorUid, String ip);
}
