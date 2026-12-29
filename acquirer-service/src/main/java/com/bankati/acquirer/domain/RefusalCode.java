package com.bankati.acquirer.domain;

/** Codes de refus communs aux trois équipes (CFL-19). */
public enum RefusalCode {
    SOLDE_INSUFFISANT,
    CARTE_BLOQUEE,
    CARTE_EXPIREE,
    PLAFOND_DEPASSE,
    OTP_INVALIDE,
    SUSPICION_FRAUDE,
    BANQUE_INDISPONIBLE,
    CARTE_INVALIDE
}
