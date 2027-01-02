package com.bankati.acquirer.service;

import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;

import com.bankati.acquirer.client.CancellationRequest;
import com.bankati.acquirer.client.CaptureRequest;
import com.bankati.acquirer.client.SwitchClient;
import com.bankati.acquirer.domain.Merchant;
import com.bankati.acquirer.domain.Payment;
import com.bankati.acquirer.dto.MerchantResponse;
import com.bankati.acquirer.dto.SaleResponse;
import com.bankati.acquirer.dto.SalesPageResponse;
import com.bankati.acquirer.exception.ForbiddenOperationException;
import com.bankati.acquirer.exception.NotFoundException;
import com.bankati.acquirer.repository.MerchantRepository;
import com.bankati.acquirer.repository.PaymentRepository;

/**
 * L'espace commerçant : voir ses ventes, les encaisser ou les annuler (CFL-65).
 *
 * userId vient toujours du jeton, jamais de la demande : un commerçant ne peut pas agir pour un autre.
 * La demande est écrite en base avant l'appel au switch. S'il ne répond pas, {@link PendingPaymentChecker} la renvoie.
 */
@Service
public class MerchantService {

    private static final Logger log = LoggerFactory.getLogger(MerchantService.class);

    private final MerchantRepository merchants;
    private final PaymentRepository payments;
    private final PaymentStore store;
    private final SwitchClient switchClient;

    public MerchantService(MerchantRepository merchants, PaymentRepository payments, PaymentStore store,
                           SwitchClient switchClient) {
        this.merchants = merchants;
        this.payments = payments;
        this.store = store;
        this.switchClient = switchClient;
    }

    public SalesPageResponse findSales(UUID userId, int page, int size) {
        Page<Payment> sales = payments.findByMerchantIdOrderByCreatedAtDescTransactionId(
                merchantOf(userId), PageRequest.of(page, size));
        return new SalesPageResponse(sales.map(SaleResponse::of).getContent(), sales.getTotalElements());
    }

    public SaleResponse capture(UUID userId, UUID transactionId) {
        UUID merchantId = merchantOf(userId);
        try (var ignored = MDC.putCloseable("transactionId", transactionId.toString())) {
            Payment sale = store.requestCapture(merchantId, transactionId);
            if (sale.isCapturing()) {
                sale = switchClient.capture(CaptureRequest.of(sale)).map(store::apply).orElse(sale);
            }
            return SaleResponse.of(sale);
        }
    }

    public SaleResponse cancel(UUID userId, UUID transactionId) {
        UUID merchantId = merchantOf(userId);
        try (var ignored = MDC.putCloseable("transactionId", transactionId.toString())) {
            Payment sale = store.requestCancellationByMerchant(merchantId, transactionId);
            if (sale.isCancelling()) {
                sale = switchClient.cancel(CancellationRequest.of(sale)).map(store::apply).orElse(sale);
            }
            return SaleResponse.of(sale);
        }
    }

    /**
     * Un ADMIN donne le commerce à un compte. On ne vérifie pas ici le rôle de ce compte : il est lu dans son jeton
     * à chaque demande, donc un simple client choisi par erreur n'entre pas dans l'espace commerçant.
     */
    public MerchantResponse assignOwner(UUID merchantId, UUID userId) {
        Merchant merchant = merchants.findById(merchantId)
                .orElseThrow(() -> new NotFoundException("Commerçant", merchantId));
        merchant.assignOwner(userId);
        merchants.save(merchant);
        log.info("Commerçant {} donné au compte {}", merchantId, userId);
        return new MerchantResponse(merchant.getId(), merchant.getName(), merchant.getOwnerUserId());
    }

    private UUID merchantOf(UUID userId) {
        return merchants.findByOwnerUserId(userId).map(Merchant::getId)
                .orElseThrow(() -> new ForbiddenOperationException("Aucun commerce n'est lié à ce compte"));
    }
}
