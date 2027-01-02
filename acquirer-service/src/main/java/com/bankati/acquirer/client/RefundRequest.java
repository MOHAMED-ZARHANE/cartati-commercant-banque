package com.bankati.acquirer.client;

import java.time.Instant;
import java.util.UUID;

import com.bankati.acquirer.domain.Money;
import com.bankati.acquirer.domain.Refund;

/** Demande de remboursement. Le switch reconnaît refundId : la même demande deux fois ne rembourse qu'une fois. */
public record RefundRequest(UUID refundId, UUID transactionId, long amount, String currency, Instant requestedAt) {

    public static RefundRequest of(Refund refund) {
        return new RefundRequest(refund.getId(), refund.getTransactionId(), Money.toCents(refund.getAmount()),
                Money.CURRENCY, refund.getRequestedAt());
    }
}
