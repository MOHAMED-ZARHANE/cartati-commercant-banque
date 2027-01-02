package com.bankati.acquirer.client;

import java.time.LocalDate;
import java.util.UUID;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

/** clearingDate est la journée choisie par le switch, elle servira au relevé du commerçant. */
@JsonIgnoreProperties(ignoreUnknown = true)
public record CaptureResponse(UUID transactionId, Status status, LocalDate clearingDate) implements SwitchResponse {

    public enum Status {
        CAPTUREE,
        /** Seulement si on renvoie l'encaissement d'une vente déjà remboursée. */
        REMBOURSEE
    }
}
