package com.bankati.acquirer.dto;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import com.bankati.acquirer.domain.Money;
import com.bankati.acquirer.domain.Payment;
import com.bankati.acquirer.domain.Refund;
import com.bankati.acquirer.domain.RefundStatus;
import com.bankati.acquirer.domain.RefusalCode;
import com.bankati.acquirer.domain.TransactionStatus;

/**
 * Une vente vue par le commerçant. pendingAction est présent si le switch n'a pas encore confirmé la demande.
 * refundedTotal ne compte que les remboursements confirmés, refunds les montre tous.
 */
public record SaleResponse(UUID transactionId, Instant createdAt, TransactionStatus status, RefusalCode refusalCode,
                           long amount, long refundedTotal, String maskedPan, LocalDate clearingDate,
                           PendingAction pendingAction, List<RefundLine> refunds) {

    public enum PendingAction {
        ENCAISSEMENT,
        ANNULATION
    }

    public record RefundLine(UUID refundId, long amount, RefundStatus status, Instant requestedAt) {
    }

    public static SaleResponse of(Payment payment, List<Refund> refunds) {
        PendingAction pendingAction = payment.isCapturing() ? PendingAction.ENCAISSEMENT
                : payment.isCancelling() ? PendingAction.ANNULATION : null;
        return new SaleResponse(payment.getTransactionId(), payment.getCreatedAt(), payment.getStatus(),
                payment.getRefusalCode(), Money.toCents(payment.getAmount()),
                Money.toCents(payment.getRefundedTotal()), payment.getMaskedPan(), payment.getClearingDate(),
                pendingAction, refunds.stream().map(refund -> new RefundLine(refund.getId(),
                        Money.toCents(refund.getAmount()), refund.getStatus(), refund.getRequestedAt())).toList());
    }
}
