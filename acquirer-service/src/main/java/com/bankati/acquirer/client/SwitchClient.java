package com.bankati.acquirer.client;

import java.net.http.HttpClient;
import java.time.Duration;
import java.util.Optional;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

import com.bankati.acquirer.config.CorrelationIdFilter;

/**
 * Envoie les paiements au switch de l'équipe B (contracts/switch-api.yaml).
 *
 * Un résultat vide veut dire « on ne sait pas » : délai dépassé, erreur ou réponse incomplète.
 * Ce n'est ni un accord ni un refus, le paiement doit rester EN_ATTENTE.
 *
 * Le contrat demande aussi un jeton de service. On l'ajoutera ici quand user-service saura le donner.
 */
@Component
public class SwitchClient {

    private static final Logger log = LoggerFactory.getLogger(SwitchClient.class);

    private final RestClient restClient;

    public SwitchClient(RestClient.Builder builder,
                        @Value("${bankati.switch.url}") String url,
                        @Value("${bankati.switch.connect-timeout}") Duration connectTimeout,
                        @Value("${bankati.switch.read-timeout}") Duration readTimeout) {
        JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(HttpClient.newBuilder()
                .version(HttpClient.Version.HTTP_1_1)
                .connectTimeout(connectTimeout)
                .build());
        factory.setReadTimeout(readTimeout);
        this.restClient = builder.baseUrl(url).requestFactory(factory).build();
    }

    public Optional<AuthenticationResponse> authenticate(AuthenticationRequest request) {
        return send("/internal/authentications", request.transactionId(), request, AuthenticationResponse.class);
    }

    public Optional<AuthorizationResponse> authorize(AuthorizationRequest request) {
        return send("/internal/authorizations", request.transactionId(), request, AuthorizationResponse.class);
    }

    private <T extends SwitchResponse> Optional<T> send(String path, UUID transactionId, Object request,
                                                        Class<T> responseType) {
        try {
            ResponseEntity<T> response = restClient.post()
                    .uri(path)
                    .headers(headers -> {
                        String correlationId = MDC.get(CorrelationIdFilter.MDC_KEY);
                        if (correlationId != null) {
                            headers.set(CorrelationIdFilter.HEADER, correlationId);
                        }
                    })
                    .body(request)
                    .retrieve()
                    .toEntity(responseType);

            // 202 : le switch n'a pas encore le résultat
            T body = response.getBody();
            if (response.getStatusCode() != HttpStatus.OK || body == null || body.status() == null
                    || !transactionId.equals(body.transactionId())) {
                log.warn("Pas de résultat du switch sur {} : HTTP {}", path, response.getStatusCode().value());
                return Optional.empty();
            }
            return Optional.of(body);
        } catch (RestClientResponseException ex) {
            // Pas de ex.getMessage() : il contient la réponse complète, qui peut répéter la carte
            log.warn("Erreur du switch sur {} : HTTP {}", path, ex.getStatusCode().value());
            return Optional.empty();
        } catch (RestClientException ex) {
            log.warn("Pas de réponse du switch sur {} : {}", path, ex.getClass().getSimpleName());
            return Optional.empty();
        }
    }
}
