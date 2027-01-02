package com.bankati.acquirer.domain;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/** Un remboursement, de tout ou d'une partie d'une vente. Il reste EN_ATTENTE jusqu'à la réponse du switch. */
@Entity
@Table(name = "refunds")
public class Refund {

    /** Créé par l'écran du commerçant, et envoyé au switch tel quel. */
    @Id
    private UUID id;

    @Column(name = "transaction_id", nullable = false, updatable = false)
    private UUID transactionId;

    @Column(nullable = false, updatable = false, precision = 15, scale = 2)
    private BigDecimal amount;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10)
    private RefundStatus status;

    /** Journée donnée par le switch. */
    @Column(name = "clearing_date")
    private LocalDate clearingDate;

    @Column(name = "requested_at", nullable = false, updatable = false)
    private Instant requestedAt;

    @Column(name = "next_check_at")
    private Instant nextCheckAt;

    protected Refund() {
        // requis par JPA
    }

    public Refund(UUID id, UUID transactionId, BigDecimal amount) {
        this.id = id;
        this.transactionId = transactionId;
        this.amount = amount;
        this.status = RefundStatus.EN_ATTENTE;
        // Coupé comme dans Payment, pour renvoyer toujours exactement la même heure au switch
        this.requestedAt = Instant.now().truncatedTo(ChronoUnit.MILLIS);
        this.nextCheckAt = requestedAt.plus(CheckDelay.ANSWER_LOST_AFTER);
    }

    public void done(LocalDate clearingDate) {
        this.status = RefundStatus.EFFECTUE;
        this.clearingDate = clearingDate;
        this.nextCheckAt = null;
    }

    public void refuse() {
        this.status = RefundStatus.REFUSE;
        this.nextCheckAt = null;
    }

    public void planNextCheck() {
        this.nextCheckAt = CheckDelay.next(requestedAt);
    }

    public boolean isPending() {
        return status == RefundStatus.EN_ATTENTE;
    }

    public boolean isCheckDue() {
        return isPending() && nextCheckAt != null && !nextCheckAt.isAfter(Instant.now());
    }

    public boolean isSameAs(UUID transactionId, BigDecimal amount) {
        return this.transactionId.equals(transactionId) && this.amount.compareTo(amount) == 0;
    }

    public UUID getId() {
        return id;
    }

    public UUID getTransactionId() {
        return transactionId;
    }

    public BigDecimal getAmount() {
        return amount;
    }

    public RefundStatus getStatus() {
        return status;
    }

    public Instant getRequestedAt() {
        return requestedAt;
    }
}
