package com.bankati.acquirer.client;

import java.util.UUID;

import com.bankati.acquirer.domain.RefusalCode;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

/** EN_ATTENTE : le switch a noté l'annulation, mais la banque C ne l'a pas encore confirmée. */
@JsonIgnoreProperties(ignoreUnknown = true)
public record CancellationResponse(UUID transactionId, Status status,
                                   RefusalCode refusalCode) implements SwitchResponse {

    public enum Status {
        EN_ATTENTE,
        ANNULEE,
        REFUSEE
    }
}
