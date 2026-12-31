package com.bankati.acquirer.client;

import java.util.UUID;

import com.bankati.acquirer.domain.RefusalCode;
import com.bankati.acquirer.domain.TransactionStatus;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

/** Ce que le switch sait d'un paiement. */
@JsonIgnoreProperties(ignoreUnknown = true)
public record TransactionView(UUID transactionId, TransactionStatus status, String authorizationCode,
                              RefusalCode refusalCode) implements SwitchResponse {

    /** Réponse 404 : le switch n'a jamais reçu ce paiement. */
    static TransactionView unknown(UUID transactionId) {
        return new TransactionView(transactionId, null, null, null);
    }

    public boolean isKnown() {
        return status != null;
    }
}
