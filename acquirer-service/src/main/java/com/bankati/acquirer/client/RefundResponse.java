package com.bankati.acquirer.client;

import java.time.LocalDate;
import java.util.UUID;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

/** transactionStatus reste CAPTUREE après un remboursement partiel. */
@JsonIgnoreProperties(ignoreUnknown = true)
public record RefundResponse(UUID refundId, UUID transactionId, Status transactionStatus,
                             LocalDate clearingDate) implements SwitchResponse {

    public enum Status {
        CAPTUREE,
        REMBOURSEE
    }

    /** Le switch a dit non : aucun argent n'a été rendu, et redemander ne changerait rien. */
    static RefundResponse refused(RefundRequest request) {
        return new RefundResponse(request.refundId(), request.transactionId(), null, null);
    }

    public boolean isRefused() {
        return transactionStatus == null;
    }

    @Override
    public Status status() {
        return transactionStatus;
    }
}
