package com.bankati.acquirer.domain;

/** Pourquoi on annule un paiement (contracts/common.yaml). */
public enum CancellationReason {
    TIMEOUT,
    COMMERCANT,
    ABANDON_CLIENT
}
