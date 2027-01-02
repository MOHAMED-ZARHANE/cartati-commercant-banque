package com.bankati.acquirer.security;

import java.time.Duration;
import java.util.List;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.web.client.RestTemplateBuilder;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.jwt.JwtClaimValidator;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtValidators;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;
import org.springframework.security.web.SecurityFilterChain;

/**
 * Qui a le droit d'appeler quoi. La boutique est ouverte à tous, l'espace commerçant demande un jeton.
 * Ce qui n'est pas écrit ici est interdit.
 *
 * Le jeton est donné par user-service à la connexion. On le vérifie ici, sans faire confiance à la gateway.
 */
@Configuration
public class SecurityConfig {

    /** Écrits par user-service dans chaque jeton d'utilisateur (contracts/auth-api.yaml). */
    private static final String ISSUER = "cartati-user-service";
    private static final String AUDIENCE = "cartati-front";

    @Bean
    SecurityFilterChain api(HttpSecurity http, ProblemSecurityHandler problems) throws Exception {
        return http
                // Pas de cookie, le jeton est dans l'en-tête Authorization : pas de risque CSRF
                .csrf(AbstractHttpConfigurer::disable)
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(routes -> routes
                        .requestMatchers("/api/shop/**", "/actuator/health/**", "/error").permitAll()
                        .requestMatchers("/swagger-ui.html", "/swagger-ui/**", "/v3/api-docs/**").permitAll()
                        .requestMatchers("/api/merchants/me/**").hasRole("COMMERCANT")
                        .requestMatchers(HttpMethod.PUT, "/api/merchants/*/owner").hasRole("ADMIN")
                        .anyRequest().denyAll())
                .oauth2ResourceServer(tokens -> tokens
                        .jwt(jwt -> jwt.jwtAuthenticationConverter(roleFromToken()))
                        .authenticationEntryPoint(problems)
                        .accessDeniedHandler(problems))
                .exceptionHandling(errors -> errors.authenticationEntryPoint(problems).accessDeniedHandler(problems))
                .build();
    }

    /** Vérifie la signature avec la clé publique de user-service, puis la date, l'émetteur et le destinataire. */
    @Bean
    JwtDecoder jwtDecoder(@Value("${bankati.user-service.url}") String userServiceUrl, RestTemplateBuilder http) {
        NimbusJwtDecoder decoder = NimbusJwtDecoder.withJwkSetUri(userServiceUrl + "/.well-known/jwks.json")
                .restOperations(http.setConnectTimeout(Duration.ofSeconds(1))
                        .setReadTimeout(Duration.ofSeconds(2)).build())
                .build();
        decoder.setJwtValidator(new DelegatingOAuth2TokenValidator<>(
                JwtValidators.createDefaultWithIssuer(ISSUER),
                new JwtClaimValidator<List<String>>("aud", aud -> aud != null && aud.contains(AUDIENCE))));
        return decoder;
    }

    /** Le champ "role" du jeton devient le rôle Spring, par exemple ROLE_COMMERCANT. */
    private static JwtAuthenticationConverter roleFromToken() {
        JwtAuthenticationConverter converter = new JwtAuthenticationConverter();
        converter.setJwtGrantedAuthoritiesConverter(
                jwt -> List.of(new SimpleGrantedAuthority("ROLE_" + jwt.getClaimAsString("role"))));
        return converter;
    }
}
