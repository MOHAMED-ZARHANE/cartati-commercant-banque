package com.bankati.acquirer.client;

import java.net.http.HttpClient;
import java.time.Duration;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;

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
 */
@Component
public class SwitchClient {

    private static final Logger log = LoggerFactory.getLogger(SwitchClient.class);

    /** Les codes du switch qui veulent dire « non, et aucun argent n'a bougé ». */
    private static final Set<String> REFUND_REFUSALS =
            Set.of("INVALID_TRANSITION", "REFUND_LIMIT_EXCEEDED", "UNKNOWN_TRANSACTION");

    private final RestClient restClient;
    private final ServiceTokenProvider tokens;

    public SwitchClient(RestClient.Builder builder, ServiceTokenProvider tokens,
                        @Value("${bankati.switch.url}") String url,
                        @Value("${bankati.switch.connect-timeout}") Duration connectTimeout,
                        @Value("${bankati.switch.read-timeout}") Duration readTimeout) {
        JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(HttpClient.newBuilder()
                .version(HttpClient.Version.HTTP_1_1)
                .connectTimeout(connectTimeout)
                .build());
        factory.setReadTimeout(readTimeout);
        this.restClient = builder.clone().baseUrl(url).requestFactory(factory).build();
        this.tokens = tokens;
    }

    public Optional<AuthenticationResponse> authenticate(AuthenticationRequest request) {
        return send("/internal/authentications", request.transactionId(), request, AuthenticationResponse.class);
    }

    public Optional<AuthorizationResponse> authorize(AuthorizationRequest request) {
        return send("/internal/authorizations", request.transactionId(), request, AuthorizationResponse.class);
    }

    public Optional<CancellationResponse> cancel(CancellationRequest request) {
        return send("/internal/cancellations", request.transactionId(), request, CancellationResponse.class);
    }

    public Optional<CaptureResponse> capture(CaptureRequest request) {
        return send("/internal/captures", request.transactionId(), request, CaptureResponse.class);
    }

    /** Trois cas : remboursé, refusé (isRefused), ou vide si on ne sait pas encore. */
    public Optional<RefundResponse> refund(RefundRequest request) {
        String path = "/internal/refunds";
        return exchange(restClient.post().uri(path).body(request), path, request.transactionId(),
                RefundResponse.class, error -> isRefundRefused(error)
                        ? Optional.of(RefundResponse.refused(request)) : Optional.empty());
    }

    /** Le statut HTTP ne suffit pas : pendant un redémarrage, un 404 peut venir d'un serveur intermédiaire. */
    private static boolean isRefundRefused(RestClientResponseException error) {
        return REFUND_REFUSALS.stream().anyMatch(error.getResponseBodyAsString()::contains);
    }

    /** Vide : le switch ne répond pas. S'il répond qu'il ne connaît pas ce paiement, isKnown() est faux. */
    public Optional<TransactionView> findTransaction(UUID transactionId) {
        String path = "/internal/transactions/" + transactionId;
        return exchange(restClient.get().uri(path), path, transactionId, TransactionView.class,
                error -> error.getStatusCode().value() == HttpStatus.NOT_FOUND.value()
                        ? Optional.of(TransactionView.unknown(transactionId)) : Optional.empty());
    }

    private <T extends SwitchResponse> Optional<T> send(String path, UUID transactionId, Object request,
                                                        Class<T> responseType) {
        return exchange(restClient.post().uri(path).body(request), path, transactionId, responseType,
                error -> Optional.empty());
    }

    private <T extends SwitchResponse> Optional<T> exchange(RestClient.RequestHeadersSpec<?> request, String path,
                                                            UUID transactionId, Class<T> responseType,
                                                            Function<RestClientResponseException, Optional<T>> whenError) {
        String token;
        try {
            token = tokens.get();
        } catch (RestClientException ex) {
            // Sans jeton, le switch n'a pas été appelé et le résultat reste inconnu.
            log.warn("Jeton de service indisponible pour {} : {}", path, ex.getClass().getSimpleName());
            return Optional.empty();
        }

        try {
            ResponseEntity<T> response = request
                    .headers(headers -> {
                        headers.setBearerAuth(token);
                        String correlationId = MDC.get(CorrelationIdFilter.MDC_KEY);
                        if (correlationId != null) {
                            headers.set(CorrelationIdFilter.HEADER, correlationId);
                        }
                    })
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
            Optional<T> expectedAnswer = whenError.apply(ex);
            if (expectedAnswer.isPresent()) {
                return expectedAnswer;
            }
            // Pas de ex.getMessage() : il contient la réponse complète, qui peut répéter la carte
            if (ex.getStatusCode().value() == HttpStatus.CONFLICT.value()) {
                // Le switch connaît déjà ce transactionId avec un autre contenu. Ce n'est jamais normal
                log.error("Conflit avec le switch sur {} : HTTP 409", path);
            } else {
                log.warn("Erreur du switch sur {} : HTTP {}", path, ex.getStatusCode().value());
            }
            return Optional.empty();
        } catch (RestClientException ex) {
            log.warn("Pas de réponse du switch sur {} : {}", path, ex.getClass().getSimpleName());
            return Optional.empty();
        }
    }
}
