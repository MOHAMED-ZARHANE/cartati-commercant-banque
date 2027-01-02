package com.bankati.acquirer.service;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import com.bankati.acquirer.client.RefundResponse;
import com.bankati.acquirer.domain.Payment;
import com.bankati.acquirer.domain.Refund;
import com.bankati.acquirer.domain.RefundStatus;
import com.bankati.acquirer.domain.TransactionStatus;
import com.bankati.acquirer.exception.IdempotencyConflictException;
import com.bankati.acquirer.exception.InvalidTransitionException;
import com.bankati.acquirer.exception.RefundLimitException;
import com.bankati.acquirer.repository.RefundRepository;

/**
 * Tout ce qui écrit un remboursement en base.
 *
 * Chaque méthode verrouille d'abord la vente. Ainsi, deux remboursements demandés au même instant passent l'un après
 * l'autre, et le deuxième voit le premier avant de calculer ce qui reste.
 */
@Component
public class RefundStore {

    private static final Logger log = LoggerFactory.getLogger(RefundStore.class);

    private final PaymentStore payments;
    private final RefundRepository refunds;

    public RefundStore(PaymentStore payments, RefundRepository refunds) {
        this.payments = payments;
        this.refunds = refunds;
    }

    /** Enregistre la demande avant l'appel au switch. Le même refundId donne toujours le même remboursement. */
    @Transactional
    public Refund open(UUID merchantId, UUID transactionId, UUID refundId, BigDecimal amount) {
        Payment sale = payments.lockSale(merchantId, transactionId);
        Optional<Refund> existing = refunds.findById(refundId);
        if (existing.isPresent()) {
            if (!existing.get().isSameAs(transactionId, amount)) {
                throw new IdempotencyConflictException("Ce remboursement existe déjà avec un autre montant");
            }
            return existing.get();
        }
        if (sale.getStatus() != TransactionStatus.CAPTUREE) {
            throw new InvalidTransitionException("Seule une vente encaissée peut être remboursée");
        }
        if (alreadyAsked(transactionId).add(amount).compareTo(sale.getAmount()) > 0) {
            throw new RefundLimitException();
        }
        log.info("Remboursement de {} DH demandé par le commerçant", amount);
        return refunds.save(new Refund(refundId, transactionId, amount));
    }

    /** Ce qui attend encore une réponse compte aussi : sinon, deux demandes rapides dépasseraient le total. */
    private BigDecimal alreadyAsked(UUID transactionId) {
        return refunds.findByTransactionIdInOrderByRequestedAt(List.of(transactionId)).stream()
                .filter(refund -> refund.getStatus() != RefundStatus.REFUSE)
                .map(Refund::getAmount)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    @Transactional(readOnly = true)
    public List<Refund> findDueForCheck() {
        return refunds.findByStatusAndNextCheckAtLessThanEqualOrderByNextCheckAt(
                RefundStatus.EN_ATTENTE, Instant.now());
    }

    /** Vide si la réponse est arrivée entre-temps. */
    @Transactional
    public Optional<Refund> startCheck(Refund due) {
        payments.lock(due.getTransactionId());
        Optional<Refund> refund = refunds.findById(due.getId()).filter(Refund::isCheckDue);
        refund.ifPresent(Refund::planNextCheck);
        return refund;
    }

    /** L'argent rendu est compté une seule fois, même si la réponse arrive deux fois. */
    @Transactional
    public void apply(RefundResponse response) {
        Payment sale = payments.lock(response.transactionId());
        Refund refund = refunds.findById(response.refundId()).orElseThrow();
        if (!refund.isPending()) {
            return;
        }
        if (response.isRefused()) {
            refund.refuse();
            log.warn("Remboursement refusé par le switch ou la banque");
            return;
        }
        refund.done(response.clearingDate());
        sale.addRefund(refund.getAmount());
        log.info("Remboursement effectué, total {} DH, vente {}", sale.getRefundedTotal(), sale.getStatus());
    }
}
