package com.bankati.acquirer.client;

import java.time.Instant;
import java.util.UUID;

/** Premier message vers le switch. C'est le seul qui contient la carte. */
public record AuthenticationRequest(UUID transactionId, long amount, String currency, SwitchMerchant merchant,
                                    Card card, Instant requestedAt) {

    public record Card(String type, String pan, String expiry, String cvv) {

        @Override
        public String toString() {
            return "Card[masqué]";
        }
    }
}
