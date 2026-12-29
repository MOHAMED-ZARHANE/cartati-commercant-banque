package com.bankati.acquirer.client;

import java.util.UUID;

import com.bankati.acquirer.domain.RefusalCode;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

@JsonIgnoreProperties(ignoreUnknown = true)
public record AuthorizationResponse(UUID transactionId, Status status, String authorizationCode,
                                    RefusalCode refusalCode) implements SwitchResponse {

    public enum Status {
        AUTORISEE,
        REFUSEE,
        ANNULEE
    }
}
