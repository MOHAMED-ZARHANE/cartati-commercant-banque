package com.bankati.acquirer.client;

import java.time.Instant;
import java.util.UUID;

/** Deuxième message, après le code OTP. La carte n'est plus dedans : C la retrouve avec authenticationId. */
public record AuthorizationRequest(UUID transactionId, long amount, String currency, String channel,
                                   SwitchMerchant merchant, Authentication payment, Instant requestedAt) {

    public record Authentication(String type, UUID authenticationId) {
    }
}
