package com.bankati.acquirer.dto;

import java.util.UUID;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;

/** amount en centimes. refundId est créé par l'écran, une fois par remboursement. */
public record RefundInput(
        @NotNull(message = "L'identifiant est obligatoire") UUID refundId,
        @NotNull(message = "Le montant est obligatoire")
        @Min(value = 1, message = "Le montant doit être positif")
        @Max(value = 100_000_000, message = "Le montant est trop grand") Long amount) {
}
