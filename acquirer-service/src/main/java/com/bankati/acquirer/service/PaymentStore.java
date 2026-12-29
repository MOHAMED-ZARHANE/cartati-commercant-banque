package com.bankati.acquirer.service;

import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import com.bankati.acquirer.client.AuthenticationResponse;
import com.bankati.acquirer.client.AuthorizationResponse;
import com.bankati.acquirer.domain.Payment;
import com.bankati.acquirer.domain.PurchaseOrder;
import com.bankati.acquirer.domain.TransactionStatus;
import com.bankati.acquirer.exception.NotFoundException;
import com.bankati.acquirer.repository.PaymentRepository;

/**
 * Tout ce qui écrit un paiement en base.
 *
 * Cette classe est séparée de PaymentService pour deux raisons : {@code @Transactional} ne marche pas quand une
 * classe appelle ses propres méthodes, et une transaction ne doit pas rester ouverte pendant l'appel au switch.
 */
@Component
public class PaymentStore {

    private static final Logger log = LoggerFactory.getLogger(PaymentStore.class);

    /** Après un refus ou une annulation, le client peut essayer encore. */
    private static final Set<TransactionStatus> RETRY_ALLOWED =
            Set.of(TransactionStatus.REFUSEE, TransactionStatus.ANNULEE);

    private final PaymentRepository payments;

    public PaymentStore(PaymentRepository payments) {
        this.payments = payments;
    }

    @Transactional
    public Payment create(PurchaseOrder order, String pan) {
        return payments.save(new Payment(order, pan));
    }

    @Transactional(readOnly = true)
    public Payment get(UUID transactionId) {
        return payments.findById(transactionId).orElseThrow(() -> unknown(transactionId));
    }

    /** Le paiement en cours ou réussi de cette commande, s'il y en a un. */
    @Transactional(readOnly = true)
    public Optional<Payment> findCurrent(UUID orderId) {
        return payments.findFirstByOrderIdAndStatusNotInOrderByCreatedAtDesc(orderId, RETRY_ALLOWED);
    }

    /** Vrai une seule fois par paiement : un double clic n'envoie pas deux autorisations. */
    @Transactional
    public boolean markAuthorizationSent(UUID transactionId) {
        Payment payment = lock(transactionId);
        if (!payment.isWaitingForOtp()) {
            return false;
        }
        payment.authorizationSent();
        return true;
    }

    @Transactional
    public Payment apply(AuthenticationResponse response) {
        return update(response.transactionId(), payment -> {
            switch (response.status()) {
                case OTP_REQUIS -> payment.otpRequired(response.authenticationId());
                case REFUSEE -> payment.refuse(response.refusalCode());
            }
        });
    }

    @Transactional
    public Payment apply(AuthorizationResponse response) {
        return update(response.transactionId(), payment -> {
            switch (response.status()) {
                case AUTORISEE -> payment.authorize(response.authorizationCode());
                case REFUSEE -> payment.refuse(response.refusalCode());
                case ANNULEE -> payment.cancel();
            }
        });
    }

    /** Seul un paiement EN_ATTENTE peut changer ici : un paiement refusé ne devient jamais accepté. */
    private Payment update(UUID transactionId, Consumer<Payment> change) {
        Payment payment = lock(transactionId);
        if (payment.isPending()) {
            change.accept(payment);
            log.info("Réponse du switch : statut {}, code de refus {}", payment.getStatus(), payment.getRefusalCode());
        }
        return payment;
    }

    private Payment lock(UUID transactionId) {
        return payments.findWithLockByTransactionId(transactionId).orElseThrow(() -> unknown(transactionId));
    }

    private static NotFoundException unknown(UUID transactionId) {
        return new NotFoundException("Paiement", transactionId);
    }
}
