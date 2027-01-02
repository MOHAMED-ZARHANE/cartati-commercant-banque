package com.bankati.acquirer.config;

import org.springframework.context.annotation.Configuration;

import io.swagger.v3.oas.annotations.OpenAPIDefinition;
import io.swagger.v3.oas.annotations.enums.SecuritySchemeType;
import io.swagger.v3.oas.annotations.info.Info;
import io.swagger.v3.oas.annotations.security.SecurityScheme;

/**
 * Documentation OpenAPI : http://localhost:8070/swagger-ui.html
 */
@Configuration
@OpenAPIDefinition(
        info = @Info(title = "Bankati - Acquirer Service", version = "0.1.0",
                description = "La boutique et la banque du commerçant (équipe A)"))
@SecurityScheme(name = OpenApiConfig.TOKEN, type = SecuritySchemeType.HTTP, scheme = "bearer", bearerFormat = "JWT")
public class OpenApiConfig {

    public static final String TOKEN = "jeton";
}
