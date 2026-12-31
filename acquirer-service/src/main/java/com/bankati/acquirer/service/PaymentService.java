package com.bankati.acquirer.service;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import com.bankati.acquirer.client.AuthenticationRequest;
import com.bankati.acquirer.client.AuthorizationRequest;
import com.bankati.acquirer.client.SwitchClient;
import com.bankati.acquirer.client.SwitchMerchant;
import com.bankati.acquirer.domain.Money;
import com.bankati.acquirer.domain.Payment;
import com.bankati.acquirer.domain.PurchaseOrder;
import com.bankati.acquirer.dto.CardRequest;
import com.bankati.acquirer.dto.PaymentResponse;
import com.bankati.acquirer.exception.InvalidTransitionException;
import com.bankati.acquirer.exception.NotFoundException;
import com.bankati.acquirer.repository.PurchaseOrderRepository;

/**
 * Le paiement en ligne, en deux étapes :
 * <ol>
 *   <li>{@link #pay} envoie la carte, et la banque C demande un code OTP au client ;</li>
 *   <li>{@link #confirm} demande l'autorisation, quand le client a tapé son code chez sa banque.</li>
 * </ol>
 * Sans réponse claire du switch, le paiement reste EN_ATTENTE. Il n'est jamais accepté par défaut.
 * {@link PendingPaymentChecker} cherche ensuite le résultat.
 */
@Service
public class PaymentService {

    private static final Logger log = LoggerFactory.getLogger(PaymentService.class);
    private static final String CURRENCY = "MAD";

    private final PurchaseOrderRepository orders;
    private final PaymentStore store;
    private final SwitchClient switchClient;
    private final SwitchMerchant merchant;
    private final String otpPageUrl;

    public PaymentService(PurchaseOrderRepository orders, PaymentStore store, SwitchClient switchClient,
                          SwitchMerchant merchant, @Value("${bankati.otp-page-url}") String otpPageUrl) {
        this.orders = orders;
        this.store = store;
        this.switchClient = switchClient;
        this.merchant = merchant;
        this.otpPageUrl = otpPageUrl;
    }

    public PaymentResponse pay(UUID orderId, CardRequest card) {
        PurchaseOrder order = orders.findById(orderId)
                .orElseThrow(() -> new NotFoundException("Commande", orderId));

        // Une commande a un seul paiement à la fois. Le cas de deux clics au même instant est dans CFL-47.
        Optional<Payment> current = store.findCurrent(orderId);
        if (current.isPresent()) {
            return toResponse(current.get());
        }

        // Enregistré avant l'envoi : si le service s'arrête, on garde une trace du paiement
        Payment payment = store.create(order, card.pan());
        try (var ignored = MDC.putCloseable("transactionId", payment.getTransactionId().toString())) {
            log.info("Paiement créé pour la commande {}, envoi au switch", orderId);
            return switchClient.authenticate(new AuthenticationRequest(payment.getTransactionId(),
                            Money.toCents(payment.getAmount()), CURRENCY, merchant,
                            new AuthenticationRequest.Card("CARTE", card.pan(), card.expiry(), card.cvv()),
                            Instant.now()))
                    .map(store::apply)
                    .map(this::toResponse)
                    .orElseGet(() -> toResponse(payment));
        }
    }

    public PaymentResponse confirm(UUID transactionId) {
        try (var ignored = MDC.putCloseable("transactionId", transactionId.toString())) {
            Payment payment = store.get(transactionId);
            if (payment.isPending() && payment.getAuthenticationId() == null) {
                throw new InvalidTransitionException("La banque n'a pas encore demandé de code pour ce paiement");
            }
            if (!store.markAuthorizationSent(transactionId)) {
                return find(transactionId);
            }
            log.info("Code OTP tapé, demande d'autorisation au switch");
            return switchClient.authorize(new AuthorizationRequest(transactionId,
                            Money.toCents(payment.getAmount()), CURRENCY, "EN_LIGNE", merchant,
                            new AuthorizationRequest.Authentication("AUTHENTIFICATION", payment.getAuthenticationId()),
                            Instant.now()))
                    .map(store::apply)
                    .map(this::toResponse)
                    .orElseGet(() -> find(transactionId));
        }
    }

    public PaymentResponse find(UUID transactionId) {
        return toResponse(store.get(transactionId));
    }

    private PaymentResponse toResponse(Payment p) {
        return new PaymentResponse(p.getTransactionId(), p.getOrderId(), p.getStatus(), p.getRefusalCode(),
                Money.toCents(p.getAmount()), p.getMaskedPan(), p.getAuthorizationCode(),
                p.isWaitingForOtp() ? otpPageUrl + p.getAuthenticationId() : null, p.getUpdatedAt());
    }
}
