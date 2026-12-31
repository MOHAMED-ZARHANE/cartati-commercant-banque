package com.bankati.acquirer.domain;

/** Pourquoi on annule un paiement (contracts/common.yaml). COMMERCANT servira avec l'espace commerçant, CFL-65. */
public enum CancellationReason {
    TIMEOUT,
    COMMERCANT,
    ABANDON_CLIENT
}
