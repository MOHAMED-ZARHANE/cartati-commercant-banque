package com.bankati.acquirer.client;

import java.util.UUID;

import com.bankati.acquirer.domain.RefusalCode;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

@JsonIgnoreProperties(ignoreUnknown = true)
public record AuthenticationResponse(UUID transactionId, Status status, UUID authenticationId,
                                     RefusalCode refusalCode) implements SwitchResponse {

    public enum Status {
        OTP_REQUIS,
        REFUSEE
    }
}
