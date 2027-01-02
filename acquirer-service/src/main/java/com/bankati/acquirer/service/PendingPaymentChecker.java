package com.bankati.acquirer.service;

import java.util.Optional;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import com.bankati.acquirer.client.CancellationRequest;
import com.bankati.acquirer.client.CaptureRequest;
import com.bankati.acquirer.client.RefundRequest;
import com.bankati.acquirer.client.SwitchClient;
import com.bankati.acquirer.client.TransactionView;
import com.bankati.acquirer.config.CorrelationIdFilter;
import com.bankati.acquirer.domain.Payment;
import com.bankati.acquirer.domain.Refund;

/**
 * Réponse tardive (CFL-46) : fait sortir les paiements de EN_ATTENTE.
 *
 * On ne renvoie jamais l'autorisation, car la première a peut-être réservé l'argent. On demande le résultat au
 * switch, et s'il n'a rien reçu, on annule.
 *
 * Il s'occupe aussi des ventes acceptées (CFL-65) : il les encaisse à 22:30, et il renvoie un encaissement, une
 * annulation ou un remboursement (CFL-66) que le switch n'a pas encore confirmé. Les renvoyer est sans danger, le
 * switch ne les fait qu'une fois.
 */
@Component
public class PendingPaymentChecker {

    private static final Logger log = LoggerFactory.getLogger(PendingPaymentChecker.class);

    private final PaymentStore store;
    private final RefundStore refunds;
    private final SwitchClient switchClient;

    public PendingPaymentChecker(PaymentStore store, RefundStore refunds, SwitchClient switchClient) {
        this.store = store;
        this.refunds = refunds;
        this.switchClient = switchClient;
    }

    @Scheduled(fixedDelayString = "${bankati.pending-check-every}")
    public void checkAll() {
        for (UUID transactionId : store.findDueForCheck()) {
            run(transactionId, () -> store.startCheck(transactionId).ifPresent(this::check));
        }
        for (Refund refund : refunds.findDueForCheck()) {
            run(refund.getTransactionId(), () -> refunds.startCheck(refund)
                    .flatMap(r -> switchClient.refund(RefundRequest.of(r)))
                    .ifPresent(refunds::apply));
        }
    }

    private static void run(UUID transactionId, Runnable check) {
        try (var ignored = MDC.putCloseable("transactionId", transactionId.toString());
             var ignoredToo = MDC.putCloseable(CorrelationIdFilter.MDC_KEY, UUID.randomUUID().toString())) {
            check.run();
        } catch (RuntimeException ex) {
            // Un paiement en erreur ne doit pas bloquer les autres
            log.error("Contrôle impossible, nouvel essai plus tard", ex);
        }
    }

    private void check(Payment payment) {
        UUID transactionId = payment.getTransactionId();
        if (payment.isCapturing()) {
            switchClient.capture(CaptureRequest.of(payment)).ifPresent(store::apply);
            return;
        }
        if (!payment.isCancellationRequested()) {
            Optional<TransactionView> view = switchClient.findTransaction(transactionId);
            if (view.isEmpty()) {
                return;
            }
            if (view.get().isKnown()) {
                store.apply(view.get());
                return;
            }
            if (!payment.isAuthorizationLost()) {
                return;
            }
            payment = store.requestCancellation(transactionId);
            if (!payment.isPending()) {
                return;
            }
        }
        switchClient.cancel(CancellationRequest.of(payment)).ifPresent(store::apply);
    }
}
