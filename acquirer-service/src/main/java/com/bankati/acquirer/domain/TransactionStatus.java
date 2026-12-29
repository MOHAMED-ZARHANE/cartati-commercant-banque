package com.bankati.acquirer.domain;

/** Statuts communs aux trois équipes (CFL-18). */
public enum TransactionStatus {
    EN_ATTENTE,
    AUTORISEE,
    REFUSEE,
    ANNULEE,
    CAPTUREE,
    REMBOURSEE
}
