package com.bankati.acquirer.domain;

import java.math.BigDecimal;
import java.time.Instant;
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

    @Id
    @Column(name = "transaction_id")
    private UUID transactionId;

    @Column(name = "order_id", nullable = false, updatable = false)
    private UUID orderId;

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
        this.amount = order.getTotal();
        this.maskedPan = pan.substring(0, 6) + "******" + pan.substring(12);
        this.status = TransactionStatus.EN_ATTENTE;
        this.createdAt = Instant.now();
        this.updatedAt = createdAt;
    }

    public void otpRequired(UUID authenticationId) {
        this.authenticationId = authenticationId;
        this.updatedAt = Instant.now();
    }

    public void authorizationSent() {
        this.authorizationRequestedAt = Instant.now();
        this.updatedAt = authorizationRequestedAt;
    }

    public void authorize(String authorizationCode) {
        this.authorizationCode = authorizationCode;
        changeStatus(TransactionStatus.AUTORISEE);
    }

    public void refuse(RefusalCode refusalCode) {
        this.refusalCode = refusalCode;
        changeStatus(TransactionStatus.REFUSEE);
    }

    public void cancel() {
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
        return isPending() && authenticationId != null && authorizationRequestedAt == null;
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

    public Instant getUpdatedAt() {
        return updatedAt;
    }
}
