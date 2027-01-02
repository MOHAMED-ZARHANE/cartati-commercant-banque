package com.bankati.acquirer.service;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;

import com.bankati.acquirer.client.CancellationRequest;
import com.bankati.acquirer.client.CaptureRequest;
import com.bankati.acquirer.client.RefundRequest;
import com.bankati.acquirer.client.SwitchClient;
import com.bankati.acquirer.domain.Merchant;
import com.bankati.acquirer.domain.Money;
import com.bankati.acquirer.domain.Payment;
import com.bankati.acquirer.domain.Refund;
import com.bankati.acquirer.dto.MerchantResponse;
import com.bankati.acquirer.dto.RefundInput;
import com.bankati.acquirer.dto.SaleResponse;
import com.bankati.acquirer.dto.SalesPageResponse;
import com.bankati.acquirer.exception.ForbiddenOperationException;
import com.bankati.acquirer.exception.NotFoundException;
import com.bankati.acquirer.repository.MerchantRepository;
import com.bankati.acquirer.repository.PaymentRepository;
import com.bankati.acquirer.repository.RefundRepository;

/**
 * L'espace commerçant : voir ses ventes, les encaisser, les annuler (CFL-65) ou les rembourser (CFL-66).
 *
 * userId vient toujours du jeton, jamais de la demande : un commerçant ne peut pas agir pour un autre.
 * La demande est écrite en base avant l'appel au switch. S'il ne répond pas, {@link PendingPaymentChecker} la renvoie.
 */
@Service
public class MerchantService {

    private static final Logger log = LoggerFactory.getLogger(MerchantService.class);

    private final MerchantRepository merchants;
    private final PaymentRepository payments;
    private final RefundRepository refunds;
    private final PaymentStore store;
    private final RefundStore refundStore;
    private final SwitchClient switchClient;

    public MerchantService(MerchantRepository merchants, PaymentRepository payments, RefundRepository refunds,
                           PaymentStore store, RefundStore refundStore, SwitchClient switchClient) {
        this.merchants = merchants;
        this.payments = payments;
        this.refunds = refunds;
        this.store = store;
        this.refundStore = refundStore;
        this.switchClient = switchClient;
    }

    public SalesPageResponse findSales(UUID userId, int page, int size) {
        Page<Payment> sales = payments.findByMerchantIdOrderByCreatedAtDescTransactionId(
                merchantOf(userId), PageRequest.of(page, size));
        Map<UUID, List<Refund>> refundsOfSale = refunds.findByTransactionIdInOrderByRequestedAt(
                        sales.map(Payment::getTransactionId).getContent())
                .stream().collect(Collectors.groupingBy(Refund::getTransactionId));
        return new SalesPageResponse(sales.map(sale -> SaleResponse.of(sale,
                refundsOfSale.getOrDefault(sale.getTransactionId(), List.of()))).getContent(),
                sales.getTotalElements());
    }

    public SaleResponse capture(UUID userId, UUID transactionId) {
        UUID merchantId = merchantOf(userId);
        try (var ignored = MDC.putCloseable("transactionId", transactionId.toString())) {
            Payment sale = store.requestCapture(merchantId, transactionId);
            if (sale.isCapturing()) {
                sale = switchClient.capture(CaptureRequest.of(sale)).map(store::apply).orElse(sale);
            }
            return toResponse(sale);
        }
    }

    public SaleResponse cancel(UUID userId, UUID transactionId) {
        UUID merchantId = merchantOf(userId);
        try (var ignored = MDC.putCloseable("transactionId", transactionId.toString())) {
            Payment sale = store.requestCancellationByMerchant(merchantId, transactionId);
            if (sale.isCancelling()) {
                sale = switchClient.cancel(CancellationRequest.of(sale)).map(store::apply).orElse(sale);
            }
            return toResponse(sale);
        }
    }

    public SaleResponse refund(UUID userId, UUID transactionId, RefundInput input) {
        UUID merchantId = merchantOf(userId);
        try (var ignored = MDC.putCloseable("transactionId", transactionId.toString())) {
            Refund refund = refundStore.open(merchantId, transactionId, input.refundId(),
                    Money.fromCents(input.amount()));
            if (refund.isPending()) {
                switchClient.refund(RefundRequest.of(refund)).ifPresent(refundStore::apply);
            }
            return toResponse(store.get(transactionId));
        }
    }

    private SaleResponse toResponse(Payment sale) {
        return SaleResponse.of(sale,
                refunds.findByTransactionIdInOrderByRequestedAt(List.of(sale.getTransactionId())));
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
