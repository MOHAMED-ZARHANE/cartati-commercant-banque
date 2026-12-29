package com.bankati.acquirer.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;

/** Carte tapée par le client. On la donne au switch tout de suite, on ne l'enregistre jamais. */
public record CardRequest(

        @NotNull
        @Pattern(regexp = "[0-9]{16}", message = "doit contenir 16 chiffres")
        String pan,

        @NotNull
        @Pattern(regexp = "20[0-9]{2}-(0[1-9]|1[0-2])", message = "doit être au format AAAA-MM")
        String expiry,

        @NotNull
        @Pattern(regexp = "[0-9]{3}", message = "doit contenir 3 chiffres")
        String cvv
) {
    /** Un record affiche tous ses champs par défaut : le numéro et le CVV finiraient dans les logs. */
    @Override
    public String toString() {
        return "CardRequest[masqué]";
    }
}
