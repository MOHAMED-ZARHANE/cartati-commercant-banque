package com.bankati.acquirer.client;

import java.time.Duration;
import java.time.Instant;
import java.util.Map;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

/**
 * Obtient un jeton de service auprès de user-service et le garde jusqu'à 30 secondes avant son expiration.
 */
@Component
public class ServiceTokenProvider {

    private final RestClient userService;
    private final String clientId;
    private final String clientSecret;
    private final String audience;

    private String token;
    private Instant renewAt = Instant.EPOCH;

    public ServiceTokenProvider(HttpClients httpClients,
                                @Value("${bankati.user-service.url}") String url,
                                @Value("${bankati.service-client.id}") String clientId,
                                @Value("${bankati.service-client.secret}") String clientSecret,
                                @Value("${bankati.service-client.audience}") String audience) {
        this.userService = httpClients.create(url, Duration.ofSeconds(1), Duration.ofSeconds(2));
        this.clientId = clientId;
        this.clientSecret = clientSecret;
        this.audience = audience;
    }

    public synchronized String get() {
        if (Instant.now().isBefore(renewAt)) {
            return token;
        }
        TokenResponse response = userService.post().uri("/api/auth/service-token")
                .body(Map.of("clientId", clientId, "clientSecret", clientSecret, "audience", audience))
                .retrieve()
                .body(TokenResponse.class);
        token = response.accessToken();
        renewAt = Instant.now().plusSeconds(response.expiresIn() - 30);
        return token;
    }

    private record TokenResponse(String accessToken, String tokenType, long expiresIn) {
        @Override
        public String toString() {
            return "TokenResponse[expiresIn=" + expiresIn + "]";
        }
    }
}
