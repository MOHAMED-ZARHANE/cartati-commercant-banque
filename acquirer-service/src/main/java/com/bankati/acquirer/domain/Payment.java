package com.bankati.acquirer.domain;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

/**
 * Un essai de paiement. Son transactionId est créé ici et reste le même jusqu'à la banque C.
 * Il commence EN_ATTENTE et y reste tant que le switch n'a pas donné de réponse claire.
 */
@Entity
@Table(name = "payments")
public class Payment {

    /** Plus long que l'appel au switch (1 s + 8 s). Après, sa réponse est vraiment perdue. */
    private static final Duration ANSWER_LOST_AFTER = Duration.ofSeconds(12);
    /** Temps laissé au client pour taper son code (hypothèse H13 du contrat). */
    private static final Duration OTP_ABANDONED_AFTER = Duration.ofMinutes(10);
    private static final Duration CHECK_EVERY = Duration.ofSeconds(5);
    /** Après deux minutes sans résultat, le switch est sûrement en panne : on demande moins souvent. */
    private static final Duration SLOW_CHECK_AFTER = Duration.ofMinutes(2);
    private static final Duration SLOW_CHECK_EVERY = Duration.ofMinutes(1);

    @Id
    @Column(name = "transaction_id")
    private UUID transactionId;

    @Column(name = "order_id", nullable = false, updatable = false)
    private UUID orderId;

    /** La commande, tant que ce paiement compte. Unique en base : une commande n'a jamais deux paiements en cours. */
    @Column(name = "active_order_id", unique = true)
    private UUID activeOrderId;

    @Column(nullable = false, updatable = false, precision = 15, scale = 2)
    private BigDecimal amount;

    /** Seule trace de la carte chez nous, par exemple 999901******0011. */
    @Column(name = "masked_pan", nullable = false, updatable = false, length = 16)
    private String maskedPan;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private TransactionStatus status;

    @Enumerated(EnumType.STRING)
    @Column(name = "refusal_code", length = 30)
    private RefusalCode refusalCode;

    @Column(name = "authorization_code", length = 6)
    private String authorizationCode;

    /** Donné par la banque C quand elle attend le code OTP du client. */
    @Column(name = "authentication_id")
    private UUID authenticationId;

    /** Moment où l'autorisation est partie vers le switch. */
    @Column(name = "authorization_requested_at")
    private Instant authorizationRequestedAt;

    /** Prochaine fois où on cherche le résultat d'un paiement en attente. En base, donc gardé après un redémarrage. */
    @Column(name = "next_check_at")
    private Instant nextCheckAt;

    /** Rempli dès qu'on décide d'annuler, avant de prévenir le switch. */
    @Enumerated(EnumType.STRING)
    @Column(name = "cancellation_reason", length = 20)
    private CancellationReason cancellationReason;

    @Column(name = "cancellation_requested_at")
    private Instant cancellationRequestedAt;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @Version
    private Long version;

    protected Payment() {
        // requis par JPA
    }

    public Payment(PurchaseOrder order, String pan) {
        this.transactionId = UUID.randomUUID();
        this.orderId = order.getId();
        this.activeOrderId = orderId;
        this.amount = order.getTotal();
        this.maskedPan = pan.substring(0, 6) + "******" + pan.substring(12);
        this.status = TransactionStatus.EN_ATTENTE;
        this.createdAt = Instant.now();
        this.updatedAt = createdAt;
        this.nextCheckAt = createdAt.plus(ANSWER_LOST_AFTER);
    }

    public void otpRequired(UUID authenticationId) {
        this.authenticationId = authenticationId;
        this.updatedAt = Instant.now();
        this.nextCheckAt = updatedAt.plus(OTP_ABANDONED_AFTER);
    }

    public void authorizationSent() {
        this.authorizationRequestedAt = Instant.now();
        this.updatedAt = authorizationRequestedAt;
        this.nextCheckAt = authorizationRequestedAt.plus(CHECK_EVERY);
    }

    /**
     * Note qu'on veut annuler. Le paiement reste EN_ATTENTE jusqu'à la confirmation du switch,
     * mais à partir d'ici il ne peut plus être accepté.
     */
    public void requestCancellation() {
        boolean clientLeft = authenticationId != null && authorizationRequestedAt == null;
        this.cancellationReason = clientLeft ? CancellationReason.ABANDON_CLIENT : CancellationReason.TIMEOUT;
        // La base garde moins de décimales que Java. On coupe ici, pour renvoyer toujours exactement la même heure
        this.cancellationRequestedAt = Instant.now().truncatedTo(ChronoUnit.MILLIS);
        this.updatedAt = cancellationRequestedAt;
    }

    public void planNextCheck() {
        Instant now = Instant.now();
        boolean recent = now.isBefore(updatedAt.plus(SLOW_CHECK_AFTER));
        this.nextCheckAt = now.plus(recent ? CHECK_EVERY : SLOW_CHECK_EVERY);
    }

    public void authorize(String authorizationCode) {
        this.authorizationCode = authorizationCode;
        changeStatus(TransactionStatus.AUTORISEE);
    }

    public void refuse(RefusalCode refusalCode) {
        this.refusalCode = refusalCode;
        this.activeOrderId = null;
        changeStatus(TransactionStatus.REFUSEE);
    }

    public void cancel() {
        this.activeOrderId = null;
        changeStatus(TransactionStatus.ANNULEE);
    }

    private void changeStatus(TransactionStatus newStatus) {
        this.status = newStatus;
        this.updatedAt = Instant.now();
    }

    public boolean isPending() {
        return status == TransactionStatus.EN_ATTENTE;
    }

    /** Vrai quand le client doit encore taper son code chez sa banque. */
    public boolean isWaitingForOtp() {
        return isPending() && authenticationId != null && authorizationRequestedAt == null
                && !isCancellationRequested();
    }

    public boolean isCheckDue() {
        return isPending() && nextCheckAt != null && !nextCheckAt.isAfter(Instant.now());
    }

    public boolean isAuthorizationSent() {
        return authorizationRequestedAt != null;
    }

    /** Vrai si l'autorisation est partie depuis assez longtemps pour ne plus pouvoir arriver chez le switch. */
    public boolean isAuthorizationLost() {
        return isAuthorizationSent()
                && authorizationRequestedAt.plus(ANSWER_LOST_AFTER).isBefore(Instant.now());
    }

    public boolean isCancellationRequested() {
        return cancellationReason != null;
    }

    public UUID getTransactionId() {
        return transactionId;
    }

    public UUID getOrderId() {
        return orderId;
    }

    public BigDecimal getAmount() {
        return amount;
    }

    public String getMaskedPan() {
        return maskedPan;
    }

    public TransactionStatus getStatus() {
        return status;
    }

    public RefusalCode getRefusalCode() {
        return refusalCode;
    }

    public String getAuthorizationCode() {
        return authorizationCode;
    }

    public UUID getAuthenticationId() {
        return authenticationId;
    }

    public Instant getAuthorizationRequestedAt() {
        return authorizationRequestedAt;
    }

    public CancellationReason getCancellationReason() {
        return cancellationReason;
    }

    public Instant getCancellationRequestedAt() {
        return cancellationRequestedAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }
}
