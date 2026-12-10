package co.fixgo.access.config;

import co.fixgo.access.dto.AccountResponse;
import co.fixgo.access.dto.AccountSummaryResponse;
import co.fixgo.access.dto.AdministratorResponse;
import co.fixgo.access.dto.CreateAdministratorRequest;
import co.fixgo.access.dto.ErrorResponse;
import co.fixgo.access.dto.LoginRequest;
import co.fixgo.access.dto.LoginResponse;
import co.fixgo.access.dto.RegisterRequest;
import co.fixgo.access.dto.UpdatePreferencesRequest;
import io.swagger.v3.core.converter.ModelConverters;
import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.security.SecurityRequirement;
import io.swagger.v3.oas.models.security.SecurityScheme;
import java.util.List;
import org.springdoc.core.customizers.OpenApiCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** OpenAPI 3 contract metadata (RNF-24). Private endpoints use a JWT bearer token (IC-03). */
@Configuration
public class OpenApiConfig {

    static final String BEARER = "bearerAuth";

    @Bean
    OpenAPI accessServiceOpenApi() {
        return new OpenAPI()
            .info(new Info()
                .title("FixGo Access Service")
                .description("Accounts, roles, login/logout, password recovery and audit (auth-service)")
                .version("0.0.1"))
            .components(new Components().addSecuritySchemes(BEARER,
                new SecurityScheme().type(SecurityScheme.Type.HTTP).scheme("bearer").bearerFormat("JWT")))
            .addSecurityItem(new SecurityRequirement().addList(BEARER));
    }

    /**
     * Adds the DTOs and the error body to the contract even before endpoints reference them
     * (springdoc only lists schemas that some endpoint uses). Harmless once endpoints exist.
     */
    @Bean
    OpenApiCustomizer dtoSchemaCustomizer() {
        return openApi -> List.of(
                RegisterRequest.class, LoginRequest.class, LoginResponse.class, AccountResponse.class,
                AccountSummaryResponse.class, UpdatePreferencesRequest.class, ErrorResponse.class,
                CreateAdministratorRequest.class, AdministratorResponse.class)
            .forEach(type -> ModelConverters.getInstance().readAll(type)
                .forEach((name, schema) -> openApi.getComponents().addSchemas(name, schema)));
    }
}
