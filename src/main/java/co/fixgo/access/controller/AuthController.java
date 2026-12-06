package co.fixgo.access.controller;

import co.fixgo.access.dto.RegisterRequest;
import co.fixgo.access.dto.RegisterResponse;
import co.fixgo.access.service.RegistrationService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Public authentication endpoints. Thin: it validates the shape, finds the caller's IP and delegates. */
@RestController
@RequestMapping("/auth")
public class AuthController {

    private final RegistrationService registration;
    private final ClientIpResolver ipResolver;

    public AuthController(RegistrationService registration, ClientIpResolver ipResolver) {
        this.registration = registration;
        this.ipResolver = ipResolver;
    }

    @PostMapping("/register")
    @ResponseStatus(HttpStatus.CREATED)
    public RegisterResponse register(@Valid @RequestBody RegisterRequest request, HttpServletRequest http) {
        return registration.register(request, ipResolver.resolve(http));
    }
}
