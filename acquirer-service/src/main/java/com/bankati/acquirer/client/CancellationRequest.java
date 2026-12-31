package com.bankati.acquirer.client;

import java.time.Instant;
import java.util.UUID;

import com.bankati.acquirer.domain.CancellationReason;

/** Demande d'annulation. On peut l'envoyer plusieurs fois : le switch n'annule qu'une fois par transactionId. */
public record CancellationRequest(UUID transactionId, CancellationReason reason, Instant requestedAt) {
}
