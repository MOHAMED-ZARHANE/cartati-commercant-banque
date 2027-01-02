package com.bankati.acquirer.domain;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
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

    /** Temps laissé au client pour taper son code (hypothèse H13 du contrat). */
    private static final Duration OTP_ABANDONED_AFTER = Duration.ofMinutes(10);
    /** Encaissement automatique, en UTC. Le switch ferme la journée à 23:00 (hypothèse H3 du contrat). */
    private static final LocalTime AUTO_CAPTURE_AT = LocalTime.of(22, 30);

    @Id
    @Column(name = "transaction_id")
    private UUID transactionId;

    @Column(name = "order_id", nullable = false, updatable = false)
    private UUID orderId;

    /** La commande, tant que ce paiement compte. Unique en base : une commande n'a jamais deux paiements en cours. */
    @Column(name = "active_order_id", unique = true)
    private UUID activeOrderId;

    /** Le commerçant à qui appartient cette vente. */
    @Column(name = "merchant_id", nullable = false, updatable = false)
    private UUID merchantId;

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

    /**
     * Prochaine fois où le service doit s'occuper de ce paiement : chercher un résultat, renvoyer une demande,
     * ou encaisser à 22:30. En base, donc gardé après un redémarrage.
     */
    @Column(name = "next_check_at")
    private Instant nextCheckAt;

    /** Rempli dès qu'on décide d'annuler, avant de prévenir le switch. */
    @Enumerated(EnumType.STRING)
    @Column(name = "cancellation_reason", length = 20)
    private CancellationReason cancellationReason;

    @Column(name = "cancellation_requested_at")
    private Instant cancellationRequestedAt;

    /** Rempli dès qu'on décide d'encaisser, avant de prévenir le switch. Ensuite, on ne peut plus annuler. */
    @Column(name = "capture_requested_at")
    private Instant captureRequestedAt;

    /** Journée donnée par le switch à l'encaissement. */
    @Column(name = "clearing_date")
    private LocalDate clearingDate;

    /** Total des remboursements confirmés par le switch. */
    @Column(name = "refunded_total", nullable = false, precision = 15, scale = 2)
    private BigDecimal refundedTotal = BigDecimal.ZERO;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @Version
    private Long version;

    protected Payment() {
        // requis par JPA
    }

    public Payment(PurchaseOrder order, UUID merchantId, String pan) {
        this.transactionId = UUID.randomUUID();
        this.orderId = order.getId();
        this.activeOrderId = orderId;
        this.merchantId = merchantId;
        this.amount = order.getTotal();
        this.maskedPan = pan.substring(0, 6) + "******" + pan.substring(12);
        this.status = TransactionStatus.EN_ATTENTE;
        this.createdAt = Instant.now();
        this.updatedAt = createdAt;
        this.nextCheckAt = createdAt.plus(CheckDelay.ANSWER_LOST_AFTER);
    }

    public void otpRequired(UUID authenticationId) {
        this.authenticationId = authenticationId;
        this.updatedAt = Instant.now();
        this.nextCheckAt = updatedAt.plus(OTP_ABANDONED_AFTER);
    }

    public void authorizationSent() {
        this.authorizationRequestedAt = Instant.now();
        this.updatedAt = authorizationRequestedAt;
        this.nextCheckAt = CheckDelay.next(authorizationRequestedAt);
    }

    /**
     * Note qu'on veut annuler. Le paiement reste EN_ATTENTE jusqu'à la confirmation du switch,
     * mais à partir d'ici il ne peut plus être accepté.
     */
    public void requestCancellation() {
        boolean clientLeft = authenticationId != null && authorizationRequestedAt == null;
        cancelBecause(clientLeft ? CancellationReason.ABANDON_CLIENT : CancellationReason.TIMEOUT);
    }

    /** Le commerçant annule une vente acceptée. Elle reste AUTORISEE jusqu'à la confirmation du switch. */
    public void requestCancellationByMerchant() {
        cancelBecause(CancellationReason.COMMERCANT);
        this.nextCheckAt = updatedAt.plus(CheckDelay.ANSWER_LOST_AFTER);
    }

    private void cancelBecause(CancellationReason reason) {
        this.cancellationReason = reason;
        this.cancellationRequestedAt = nowForMessages();
        this.updatedAt = cancellationRequestedAt;
    }

    /** Note qu'on veut encaisser. La vente reste AUTORISEE jusqu'à la confirmation du switch. */
    public void requestCapture() {
        this.captureRequestedAt = nowForMessages();
        this.updatedAt = captureRequestedAt;
        this.nextCheckAt = updatedAt.plus(CheckDelay.ANSWER_LOST_AFTER);
    }

    /** La base garde moins de décimales que Java. On coupe ici, pour renvoyer toujours exactement la même heure. */
    private static Instant nowForMessages() {
        return Instant.now().truncatedTo(ChronoUnit.MILLIS);
    }

    public void planNextCheck() {
        this.nextCheckAt = CheckDelay.next(updatedAt);
    }

    public void authorize(String authorizationCode) {
        this.authorizationCode = authorizationCode;
        changeStatus(TransactionStatus.AUTORISEE);
        this.nextCheckAt = nextAutoCapture();
    }

    public void capture(LocalDate clearingDate) {
        this.clearingDate = clearingDate;
        changeStatus(TransactionStatus.CAPTUREE);
        this.nextCheckAt = null;
    }

    /** La vente reste CAPTUREE après un remboursement partiel, et devient REMBOURSEE quand tout est rendu. */
    public void addRefund(BigDecimal refund) {
        this.refundedTotal = refundedTotal.add(refund);
        changeStatus(refundedTotal.compareTo(amount) == 0 ? TransactionStatus.REMBOURSEE : TransactionStatus.CAPTUREE);
    }

    /** Aujourd'hui à 22:30 UTC, ou demain si c'est déjà passé. */
    private static Instant nextAutoCapture() {
        OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
        OffsetDateTime today = now.with(AUTO_CAPTURE_AT);
        return (today.isAfter(now) ? today : today.plusDays(1)).toInstant();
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
        return (isPending() || isAuthorized()) && nextCheckAt != null && !nextCheckAt.isAfter(Instant.now());
    }

    public boolean isAuthorized() {
        return status == TransactionStatus.AUTORISEE;
    }

    /** Vrai quand une annulation est demandée, mais pas encore confirmée par le switch. */
    public boolean isCancelling() {
        return isCancellationRequested() && (isPending() || isAuthorized());
    }

    /** Vrai quand un encaissement est demandé, mais pas encore confirmé par le switch. */
    public boolean isCapturing() {
        return captureRequestedAt != null && isAuthorized();
    }

    public boolean isAuthorizationSent() {
        return authorizationRequestedAt != null;
    }

    /** Vrai si l'autorisation est partie depuis assez longtemps pour ne plus pouvoir arriver chez le switch. */
    public boolean isAuthorizationLost() {
        return isAuthorizationSent()
                && authorizationRequestedAt.plus(CheckDelay.ANSWER_LOST_AFTER).isBefore(Instant.now());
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

    public UUID getMerchantId() {
        return merchantId;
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

    public Instant getCaptureRequestedAt() {
        return captureRequestedAt;
    }

    public LocalDate getClearingDate() {
        return clearingDate;
    }

    public BigDecimal getRefundedTotal() {
        return refundedTotal;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }
}
