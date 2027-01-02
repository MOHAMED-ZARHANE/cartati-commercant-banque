package com.bankati.acquirer.service;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.Predicate;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import com.bankati.acquirer.client.AuthenticationResponse;
import com.bankati.acquirer.client.AuthorizationResponse;
import com.bankati.acquirer.client.CancellationResponse;
import com.bankati.acquirer.client.CaptureResponse;
import com.bankati.acquirer.client.TransactionView;
import com.bankati.acquirer.domain.Payment;
import com.bankati.acquirer.domain.PurchaseOrder;
import com.bankati.acquirer.domain.TransactionStatus;
import com.bankati.acquirer.exception.InvalidTransitionException;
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

    /** Les autres statuts ne changent plus tout seuls. */
    private static final Set<TransactionStatus> TO_CHECK =
            Set.of(TransactionStatus.EN_ATTENTE, TransactionStatus.AUTORISEE);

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
    public Started findOrCreate(UUID orderId, UUID merchantId, String pan) {
        PurchaseOrder order = orders.findWithLockById(orderId)
                .orElseThrow(() -> new NotFoundException("Commande", orderId));
        return payments.findFirstByOrderIdAndStatusNotInOrderByCreatedAtDesc(orderId, RETRY_ALLOWED)
                .map(current -> new Started(current, false))
                .orElseGet(() -> new Started(payments.save(new Payment(order, merchantId, pan)), true));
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

    /** Les paiements dont il est temps de s'occuper. */
    @Transactional(readOnly = true)
    public List<UUID> findDueForCheck() {
        return payments.findByStatusInAndNextCheckAtLessThanEqualOrderByNextCheckAt(TO_CHECK, Instant.now())
                .stream().map(Payment::getTransactionId).toList();
    }

    /**
     * Commence un contrôle. Vide si le paiement a changé entre-temps, par exemple si le client vient de valider.
     * Si aucune autorisation n'est partie, il n'y a pas de résultat à chercher : on annule tout de suite.
     * Une vente acceptée arrive ici à 22:30 : on l'encaisse.
     */
    @Transactional
    public Optional<Payment> startCheck(UUID transactionId) {
        Payment payment = lock(transactionId);
        if (!payment.isCheckDue()) {
            return Optional.empty();
        }
        if (payment.isPending() && !payment.isAuthorizationSent() && !payment.isCancellationRequested()) {
            cancel(payment);
        }
        if (payment.isAuthorized() && !payment.isCancelling() && !payment.isCapturing()) {
            payment.requestCapture();
            log.info("Encaissement automatique décidé");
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

    /** Le commerçant encaisse. Un double clic ne change rien : la vente garde sa première demande. */
    @Transactional
    public Payment requestCapture(UUID merchantId, UUID transactionId) {
        Payment payment = lockSale(merchantId, transactionId);
        if (payment.isCapturing() || payment.getStatus() == TransactionStatus.CAPTUREE) {
            return payment;
        }
        if (!payment.isAuthorized() || payment.isCancelling()) {
            throw new InvalidTransitionException("Seule une vente acceptée et pas annulée peut être encaissée");
        }
        payment.requestCapture();
        log.info("Encaissement demandé par le commerçant");
        return payment;
    }

    /** Le commerçant annule. Après l'encaissement c'est trop tard, il faut rembourser. */
    @Transactional
    public Payment requestCancellationByMerchant(UUID merchantId, UUID transactionId) {
        Payment payment = lockSale(merchantId, transactionId);
        if (payment.getStatus() == TransactionStatus.ANNULEE || payment.isAuthorized() && payment.isCancelling()) {
            return payment;
        }
        if (!payment.isAuthorized() || payment.isCapturing()) {
            throw new InvalidTransitionException("Seule une vente acceptée et pas encaissée peut être annulée");
        }
        payment.requestCancellationByMerchant();
        log.info("Annulation demandée par le commerçant");
        return payment;
    }

    /** La vente d'un autre commerçant est « introuvable » : on ne dit pas qu'elle existe. */
    Payment lockSale(UUID merchantId, UUID transactionId) {
        Payment payment = lock(transactionId);
        if (!payment.getMerchantId().equals(merchantId)) {
            throw unknown(transactionId);
        }
        return payment;
    }

    private static void cancel(Payment payment) {
        payment.requestCancellation();
        log.info("Annulation décidée, raison {}", payment.getCancellationReason());
    }

    @Transactional
    public Payment apply(AuthenticationResponse response) {
        return update(response.transactionId(), Payment::isPending, payment -> {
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
        return update(response.transactionId(), Payment::isPending, payment -> {
            switch (response.status()) {
                case AUTORISEE -> authorize(payment, response.authorizationCode());
                case REFUSEE -> payment.refuse(response.refusalCode());
                case ANNULEE -> payment.cancel();
            }
        });
    }

    @Transactional
    public Payment apply(TransactionView view) {
        return update(view.transactionId(), Payment::isPending, payment -> {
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
        return update(response.transactionId(), Payment::isCancelling, payment -> {
            switch (response.status()) {
                case ANNULEE -> payment.cancel();
                case REFUSEE -> payment.refuse(response.refusalCode());
                case EN_ATTENTE -> { /* la banque n'a pas encore confirmé, on redemandera */ }
            }
        });
    }

    @Transactional
    public Payment apply(CaptureResponse response) {
        return update(response.transactionId(), Payment::isCapturing,
                payment -> payment.capture(response.clearingDate()));
    }

    /** L'annulation est plus forte : un accord qui arrive après elle ne compte plus. */
    private static void authorize(Payment payment, String authorizationCode) {
        if (payment.isCancellationRequested()) {
            log.warn("Accord arrivé après l'annulation, ignoré");
            return;
        }
        payment.authorize(authorizationCode);
    }

    /**
     * Écrit une réponse du switch, seulement si on l'attend encore. Une réponse en retard ne change rien :
     * un paiement refusé ne devient jamais accepté, une vente annulée n'est jamais encaissée.
     */
    private Payment update(UUID transactionId, Predicate<Payment> expected, Consumer<Payment> change) {
        Payment payment = lock(transactionId);
        if (expected.test(payment)) {
            change.accept(payment);
            log.info("Réponse du switch : statut {}, code de refus {}", payment.getStatus(), payment.getRefusalCode());
        }
        return payment;
    }

    /** À appeler seulement dans une transaction déjà ouverte : le verrou dure jusqu'à sa fin. */
    Payment lock(UUID transactionId) {
        return payments.findWithLockByTransactionId(transactionId).orElseThrow(() -> unknown(transactionId));
    }

    private static NotFoundException unknown(UUID transactionId) {
        return new NotFoundException("Paiement", transactionId);
    }
}
