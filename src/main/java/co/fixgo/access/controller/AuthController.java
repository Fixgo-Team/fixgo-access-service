package co.fixgo.access.controller;

import co.fixgo.access.dto.LoginRequest;
import co.fixgo.access.dto.LoginResponse;
import co.fixgo.access.dto.RegisterRequest;
import co.fixgo.access.dto.RegisterResponse;
import co.fixgo.access.service.LoginService;
import co.fixgo.access.service.RegistrationService;
import co.fixgo.access.dto.ErrorResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.ExampleObject;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.security.SecurityRequirements;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Public authentication endpoints. Thin: it validates the shape, finds the caller's IP and delegates. */
@RestController
@RequestMapping("/auth")
@Tag(name = "Authentication", description = "Public account endpoints")
public class AuthController {

    private final RegistrationService registration;
    private final LoginService logins;
    private final ClientIpResolver ipResolver;

    public AuthController(RegistrationService registration, LoginService logins, ClientIpResolver ipResolver) {
        this.registration = registration;
        this.logins = logins;
        this.ipResolver = ipResolver;
    }

    @PostMapping("/register")
    @ResponseStatus(HttpStatus.CREATED)
    @SecurityRequirements // public: no bearer token
    @Operation(summary = "Registers a client account (RF1.1)",
        description = "Creates the account in the identity provider and in auth-service, the profile in "
            + "client-service and requests the verification email. If any step fails, everything is undone "
            + "and the user can try again. Leading and trailing spaces of text fields are ignored; the "
            + "password is taken as sent. The account stays PENDING_VERIFICATION until the email is verified.")
    @ApiResponse(responseCode = "201", description = "Account created, pending email verification")
    @ApiResponse(responseCode = "400", description = "Invalid or malformed fields (see errors[])",
        content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ErrorResponse.class),
            examples = @ExampleObject(value = "{\"type\":\"about:blank\",\"title\":\"Validation failed\","
                + "\"status\":400,\"detail\":\"One or more fields are invalid\",\"instance\":\"/auth/register\","
                + "\"code\":\"VALIDATION_ERROR\",\"errors\":[{\"field\":\"password\","
                + "\"message\":\"must contain at least one letter and one number\"}]}")))
    @ApiResponse(responseCode = "409", description = "Email, username or document already registered",
        content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ErrorResponse.class)))
    @ApiResponse(responseCode = "422", description = "Business rule not met: must be an adult (RN-10) and accept the data policy (RL-01)",
        content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ErrorResponse.class)))
    @ApiResponse(responseCode = "503", description = "An external service failed; nothing was created and the user can retry",
        content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ErrorResponse.class)))
    public RegisterResponse register(@Valid @RequestBody RegisterRequest request, HttpServletRequest http) {
        return registration.register(request, ipResolver.resolve(http));
    }

    @PostMapping("/login")
    @SecurityRequirements // public: no bearer token
    @Operation(summary = "Signs in with email and password (RF1.2)",
        description = "Returns the tokens issued by the identity provider. At most 10 attempts per IP every 5 "
            + "minutes (RNF-18); 5 consecutive wrong passwords lock the account for 15 minutes. The email must be "
            + "verified (RF1.1): the first login after verifying it activates the account. rememberMe is stored "
            + "with the attempt; session expiry is not applied by this endpoint.")
    @ApiResponse(responseCode = "200", description = "Signed in")
    @ApiResponse(responseCode = "400", description = "Invalid or malformed fields (see errors[])",
        content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ErrorResponse.class)))
    @ApiResponse(responseCode = "401", description = "Wrong email or password, or account locked; the answer is the same",
        content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ErrorResponse.class)))
    @ApiResponse(responseCode = "403", description = "Right password, but the email is not verified or the account is suspended or deactivated",
        content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ErrorResponse.class)))
    @ApiResponse(responseCode = "429", description = "Too many attempts from this IP",
        content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ErrorResponse.class)))
    @ApiResponse(responseCode = "503", description = "The identity provider failed; it does not count towards the lock",
        content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ErrorResponse.class)))
    public LoginResponse login(@Valid @RequestBody LoginRequest request, HttpServletRequest http) {
        return logins.login(request, ipResolver.resolve(http), http.getHeader(HttpHeaders.USER_AGENT));
    }
}
