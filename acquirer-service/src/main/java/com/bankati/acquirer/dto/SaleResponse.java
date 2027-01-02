package com.bankati.acquirer.dto;

import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

import com.bankati.acquirer.domain.Money;
import com.bankati.acquirer.domain.Payment;
import com.bankati.acquirer.domain.RefusalCode;
import com.bankati.acquirer.domain.TransactionStatus;

/** Une vente vue par le commerçant. pendingAction est présent si le switch n'a pas encore confirmé la demande. */
public record SaleResponse(UUID transactionId, Instant createdAt, TransactionStatus status, RefusalCode refusalCode,
                           long amount, long refundedTotal, String maskedPan, LocalDate clearingDate,
                           PendingAction pendingAction) {

    public enum PendingAction {
        ENCAISSEMENT,
        ANNULATION
    }

    public static SaleResponse of(Payment payment) {
        PendingAction pendingAction = payment.isCapturing() ? PendingAction.ENCAISSEMENT
                : payment.isCancelling() ? PendingAction.ANNULATION : null;
        // refundedTotal vaut 0 en attendant le remboursement (CFL-66)
        return new SaleResponse(payment.getTransactionId(), payment.getCreatedAt(), payment.getStatus(),
                payment.getRefusalCode(), Money.toCents(payment.getAmount()), 0, payment.getMaskedPan(),
                payment.getClearingDate(), pendingAction);
    }
}
