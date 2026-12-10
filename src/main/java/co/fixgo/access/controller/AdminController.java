package co.fixgo.access.controller;

import co.fixgo.access.config.BearerTokenAuthenticationFilter.AuthenticatedUser;
import co.fixgo.access.dto.AdministratorResponse;
import co.fixgo.access.dto.CreateAdministratorRequest;
import co.fixgo.access.dto.ErrorResponse;
import co.fixgo.access.service.AdministratorService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Operations only an administrator may do (RF1.3, RNF-16). Thin: it checks the role and delegates. */
@RestController
@RequestMapping("/admin")
@Tag(name = "Administration", description = "Operations restricted to the ADMIN role")
public class AdminController {

    private final AdministratorService administrators;
    private final ClientIpResolver ipResolver;

    public AdminController(AdministratorService administrators, ClientIpResolver ipResolver) {
        this.administrators = administrators;
        this.ipResolver = ipResolver;
    }

    @PostMapping("/administrators")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasRole('ADMIN')")
    @Operation(summary = "Creates another administrator account (RF1.3)",
        description = "Only an administrator with an active account. The new account is ACTIVE with its email already "
            + "verified; the password is chosen by the administrator who creates it and is never returned. There is no "
            + "public registration of administrators.")
    @ApiResponse(responseCode = "201", description = "Administrator created")
    @ApiResponse(responseCode = "400", description = "Invalid or malformed fields (see errors[])",
        content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ErrorResponse.class)))
    @ApiResponse(responseCode = "401", description = "Missing, invalid or expired token",
        content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ErrorResponse.class)))
    @ApiResponse(responseCode = "403", description = "The caller is not an administrator, or its account is not active",
        content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ErrorResponse.class)))
    @ApiResponse(responseCode = "409", description = "Email, username or document already registered",
        content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ErrorResponse.class)))
    @ApiResponse(responseCode = "422", description = "The new administrator must be of legal age (RN-10)",
        content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ErrorResponse.class)))
    @ApiResponse(responseCode = "503", description = "The identity provider failed; nothing was created",
        content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ErrorResponse.class)))
    public AdministratorResponse createAdministrator(@Valid @RequestBody CreateAdministratorRequest request,
                                                     @AuthenticationPrincipal AuthenticatedUser caller,
                                                     HttpServletRequest http) {
        return administrators.create(request, caller.uid(), ipResolver.resolve(http));
    }
}
