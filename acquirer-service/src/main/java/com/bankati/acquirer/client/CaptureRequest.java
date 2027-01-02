package com.bankati.acquirer.client;

import java.time.Instant;
import java.util.UUID;

import com.bankati.acquirer.domain.Money;
import com.bankati.acquirer.domain.Payment;

/** Demande d'encaissement, toujours du montant entier. Le switch n'encaisse qu'une fois par transactionId. */
public record CaptureRequest(UUID transactionId, long amount, String currency, Instant requestedAt) {

    public static CaptureRequest of(Payment payment) {
        return new CaptureRequest(payment.getTransactionId(), Money.toCents(payment.getAmount()), Money.CURRENCY,
                payment.getCaptureRequestedAt());
    }
}
