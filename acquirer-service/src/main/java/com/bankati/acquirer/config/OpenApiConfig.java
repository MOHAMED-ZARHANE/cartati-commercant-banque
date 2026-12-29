package com.bankati.acquirer.config;

import org.springframework.context.annotation.Configuration;

import io.swagger.v3.oas.annotations.OpenAPIDefinition;
import io.swagger.v3.oas.annotations.info.Info;

/**
 * Documentation OpenAPI : http://localhost:8070/swagger-ui.html
 */
@Configuration
@OpenAPIDefinition(
        info = @Info(title = "Bankati - Acquirer Service", version = "0.1.0",
                description = "La boutique et la banque du commerçant (équipe A)"))
public class OpenApiConfig {
}
