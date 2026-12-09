package co.fixgo.access.service;

import co.fixgo.access.dto.RegisterRequest;
import co.fixgo.access.dto.RegisterResponse;

/** Client registration (RF1.1). */
public interface RegistrationService {

    /**
     * @param request the registration data
     * @param ip      caller IP for the audit record (may be null)
     * @throws co.fixgo.access.exception.BusinessRuleException   RN-10 or RL-01 not met
     * @throws co.fixgo.access.exception.FieldValidationException a field is invalid after normalization
     * @throws co.fixgo.access.exception.ConflictException        email, username or document already used (RN-11)
     * @throws co.fixgo.access.exception.ExternalServiceException the identity provider failed
     */
    RegisterResponse register(RegisterRequest request, String ip);
}
