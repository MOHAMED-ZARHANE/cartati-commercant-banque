package com.bankati.acquirer.client;

import java.time.Instant;
import java.util.UUID;

import com.bankati.acquirer.domain.CancellationReason;
import com.bankati.acquirer.domain.Payment;

/** Demande d'annulation. On peut l'envoyer plusieurs fois : le switch n'annule qu'une fois par transactionId. */
public record CancellationRequest(UUID transactionId, CancellationReason reason, Instant requestedAt) {

    public static CancellationRequest of(Payment payment) {
        return new CancellationRequest(payment.getTransactionId(), payment.getCancellationReason(),
                payment.getCancellationRequestedAt());
    }
}
