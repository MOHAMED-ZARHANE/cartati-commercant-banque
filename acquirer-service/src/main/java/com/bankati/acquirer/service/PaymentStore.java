package com.bankati.acquirer.service;

import java.time.Instant;
import java.util.List;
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
import com.bankati.acquirer.client.CancellationResponse;
import com.bankati.acquirer.client.TransactionView;
import com.bankati.acquirer.domain.Payment;
import com.bankati.acquirer.domain.PurchaseOrder;
import com.bankati.acquirer.domain.TransactionStatus;
import com.bankati.acquirer.exception.NotFoundException;
import com.bankati.acquirer.repository.PaymentRepository;
import com.bankati.acquirer.repository.PurchaseOrderRepository;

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

    /** isNew est vrai pour une seule demande : c'est elle qui appelle le switch. */
    public record Started(Payment payment, boolean isNew) {
    }

    private final PurchaseOrderRepository orders;
    private final PaymentRepository payments;

    public PaymentStore(PurchaseOrderRepository orders, PaymentRepository payments) {
        this.orders = orders;
        this.payments = payments;
    }

    /**
     * Donne le paiement en cours ou réussi de la commande, ou en crée un.
     * Sans le verrou, deux clics au même instant liraient tous les deux « pas encore payé ».
     */
    @Transactional
    public Started findOrCreate(UUID orderId, String pan) {
        PurchaseOrder order = orders.findWithLockById(orderId)
                .orElseThrow(() -> new NotFoundException("Commande", orderId));
        return payments.findFirstByOrderIdAndStatusNotInOrderByCreatedAtDesc(orderId, RETRY_ALLOWED)
                .map(current -> new Started(current, false))
                .orElseGet(() -> new Started(payments.save(new Payment(order, pan)), true));
    }

    @Transactional(readOnly = true)
    public Payment get(UUID transactionId) {
        return payments.findById(transactionId).orElseThrow(() -> unknown(transactionId));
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

    /** Les paiements en attente qu'il est temps de contrôler. */
    @Transactional(readOnly = true)
    public List<UUID> findDueForCheck() {
        return payments.findByStatusAndNextCheckAtLessThanEqualOrderByNextCheckAt(
                        TransactionStatus.EN_ATTENTE, Instant.now())
                .stream().map(Payment::getTransactionId).toList();
    }

    /**
     * Commence un contrôle. Vide si le paiement a changé entre-temps, par exemple si le client vient de valider.
     * Si aucune autorisation n'est partie, il n'y a pas de résultat à chercher : on annule tout de suite.
     */
    @Transactional
    public Optional<Payment> startCheck(UUID transactionId) {
        Payment payment = lock(transactionId);
        if (!payment.isCheckDue()) {
            return Optional.empty();
        }
        if (!payment.isAuthorizationSent() && !payment.isCancellationRequested()) {
            cancel(payment);
        }
        payment.planNextCheck();
        return Optional.of(payment);
    }

    /** Écrit en base avant l'envoi : si le service s'arrête ici, l'annulation repart au prochain contrôle. */
    @Transactional
    public Payment requestCancellation(UUID transactionId) {
        Payment payment = lock(transactionId);
        if (payment.isPending() && !payment.isCancellationRequested()) {
            cancel(payment);
        }
        return payment;
    }

    private static void cancel(Payment payment) {
        payment.requestCancellation();
        log.info("Annulation décidée, raison {}", payment.getCancellationReason());
    }

    @Transactional
    public Payment apply(AuthenticationResponse response) {
        return update(response.transactionId(), payment -> {
            switch (response.status()) {
                case OTP_REQUIS -> {
                    if (!payment.isCancellationRequested()) {
                        payment.otpRequired(response.authenticationId());
                    }
                }
                case REFUSEE -> payment.refuse(response.refusalCode());
            }
        });
    }

    @Transactional
    public Payment apply(AuthorizationResponse response) {
        return update(response.transactionId(), payment -> {
            switch (response.status()) {
                case AUTORISEE -> authorize(payment, response.authorizationCode());
                case REFUSEE -> payment.refuse(response.refusalCode());
                case ANNULEE -> payment.cancel();
            }
        });
    }

    @Transactional
    public Payment apply(TransactionView view) {
        return update(view.transactionId(), payment -> {
            switch (view.status()) {
                case AUTORISEE -> authorize(payment, view.authorizationCode());
                case REFUSEE -> payment.refuse(view.refusalCode());
                case ANNULEE -> payment.cancel();
                case EN_ATTENTE -> { /* le switch attend encore la banque, on redemandera */ }
                // Impossible avant notre demande de capture : on garde EN_ATTENTE et on le signale
                case CAPTUREE, REMBOURSEE -> log.error("Statut inattendu chez le switch : {}", view.status());
            }
        });
    }

    @Transactional
    public Payment apply(CancellationResponse response) {
        return update(response.transactionId(), payment -> {
            switch (response.status()) {
                case ANNULEE -> payment.cancel();
                case REFUSEE -> payment.refuse(response.refusalCode());
                case EN_ATTENTE -> { /* la banque n'a pas encore confirmé, on redemandera */ }
            }
        });
    }

    /** L'annulation est plus forte : un accord qui arrive après elle ne compte plus. */
    private static void authorize(Payment payment, String authorizationCode) {
        if (payment.isCancellationRequested()) {
            log.warn("Accord arrivé après l'annulation, ignoré");
            return;
        }
        payment.authorize(authorizationCode);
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
