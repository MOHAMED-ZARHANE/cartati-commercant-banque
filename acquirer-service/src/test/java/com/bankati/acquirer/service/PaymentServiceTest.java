package com.bankati.acquirer.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import com.bankati.acquirer.client.AuthenticationRequest;
import com.bankati.acquirer.client.AuthenticationResponse;
import com.bankati.acquirer.client.AuthorizationResponse;
import com.bankati.acquirer.client.SwitchClient;
import com.bankati.acquirer.client.SwitchMerchant;
import com.bankati.acquirer.domain.OrderLine;
import com.bankati.acquirer.domain.Payment;
import com.bankati.acquirer.domain.Product;
import com.bankati.acquirer.domain.PurchaseOrder;
import com.bankati.acquirer.domain.RefusalCode;
import com.bankati.acquirer.domain.TransactionStatus;
import com.bankati.acquirer.dto.CardRequest;
import com.bankati.acquirer.dto.PaymentResponse;
import com.bankati.acquirer.exception.InvalidTransitionException;
import com.bankati.acquirer.exception.NotFoundException;
import com.bankati.acquirer.repository.PaymentRepository;
import com.bankati.acquirer.repository.PurchaseOrderRepository;

/** Règles du paiement, sans base ni réseau : la base et le switch sont simulés avec Mockito. */
@ExtendWith(MockitoExtension.class)
class PaymentServiceTest {

    private static final UUID ORDER_ID = UUID.randomUUID();
    private static final UUID MERCHANT_ID = UUID.randomUUID();
    private static final UUID AUTHENTICATION_ID = UUID.randomUUID();
    private static final CardRequest CARD = new CardRequest("9999010000000011", "2029-05", "739");

    @Mock
    private PurchaseOrderRepository orders;
    @Mock
    private PaymentRepository payments;
    @Mock
    private SwitchClient switchClient;

    private PaymentService service;
    private PurchaseOrder order;

    @BeforeEach
    void setUp() {
        SwitchMerchant merchant = new SwitchMerchant(MERCHANT_ID, "Boutique Maroua", "MA");
        service = new PaymentService(new PaymentStore(orders, payments), switchClient, merchant, "http://banque/otp/");
        Product product = new Product("Coussin", "En laine", new BigDecimal("199.90"));
        order = new PurchaseOrder(List.of(new OrderLine(product, 2)));
    }

    @Test
    void payment_waits_for_the_otp() {
        orderExists();
        Payment payment = paymentIsSaved();
        when(switchClient.authenticate(any())).thenReturn(Optional.of(otpAsked(payment)));

        PaymentResponse response = service.pay(ORDER_ID, CARD);

        assertThat(response.status()).isEqualTo(TransactionStatus.EN_ATTENTE);
        assertThat(response.otpUrl()).isEqualTo("http://banque/otp/" + AUTHENTICATION_ID);
        assertThat(response.amount()).isEqualTo(39980);
    }

    @Test
    void payment_stays_pending_without_an_answer() {
        orderExists();
        when(payments.save(any())).thenAnswer(call -> call.getArgument(0));
        when(switchClient.authenticate(any())).thenReturn(Optional.empty());

        PaymentResponse response = service.pay(ORDER_ID, CARD);

        assertThat(response.status()).isEqualTo(TransactionStatus.EN_ATTENTE);
        assertThat(response.otpUrl()).isNull();
    }

    @Test
    void transaction_id_sent_is_the_one_saved() {
        orderExists();
        ArgumentCaptor<Payment> saved = ArgumentCaptor.captor();
        when(payments.save(saved.capture())).thenAnswer(call -> call.getArgument(0));
        ArgumentCaptor<AuthenticationRequest> sent = ArgumentCaptor.captor();
        when(switchClient.authenticate(sent.capture())).thenReturn(Optional.empty());

        service.pay(ORDER_ID, CARD);

        assertThat(sent.getValue().transactionId()).isEqualTo(saved.getValue().getTransactionId());
        assertThat(saved.getValue().getMaskedPan()).isEqualTo("999901******0011");
    }

    @Test
    void confirmation_accepts_or_refuses() {
        Payment accepted = waitingForOtp();
        when(switchClient.authorize(any())).thenReturn(Optional.of(new AuthorizationResponse(
                accepted.getTransactionId(), AuthorizationResponse.Status.AUTORISEE, "A1B2C3", null)));
        assertThat(service.confirm(accepted.getTransactionId()).status()).isEqualTo(TransactionStatus.AUTORISEE);

        Payment refused = waitingForOtp();
        when(switchClient.authorize(any())).thenReturn(Optional.of(new AuthorizationResponse(
                refused.getTransactionId(), AuthorizationResponse.Status.REFUSEE, null, RefusalCode.OTP_INVALIDE)));
        PaymentResponse response = service.confirm(refused.getTransactionId());
        assertThat(response.status()).isEqualTo(TransactionStatus.REFUSEE);
        assertThat(response.refusalCode()).isEqualTo(RefusalCode.OTP_INVALIDE);
    }

    @Test
    void a_refused_payment_never_becomes_accepted() {
        Payment payment = waitingForOtp();
        payment.refuse(RefusalCode.OTP_INVALIDE);

        // Même si une réponse « acceptée » arrive en retard
        new PaymentStore(orders, payments).apply(new AuthorizationResponse(
                payment.getTransactionId(), AuthorizationResponse.Status.AUTORISEE, "A1B2C3", null));
        assertThat(payment.getStatus()).isEqualTo(TransactionStatus.REFUSEE);

        service.confirm(payment.getTransactionId());
        verify(switchClient, never()).authorize(any());
    }

    @Test
    void confirmation_needs_the_otp_step() {
        Payment payment = new Payment(order, MERCHANT_ID, CARD.pan());
        when(payments.findById(payment.getTransactionId())).thenReturn(Optional.of(payment));

        assertThatThrownBy(() -> service.confirm(payment.getTransactionId()))
                .isInstanceOf(InvalidTransitionException.class);
    }

    @Test
    void unknown_order_is_not_sent_to_the_switch() {
        when(orders.findWithLockById(ORDER_ID)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.pay(ORDER_ID, CARD)).isInstanceOf(NotFoundException.class);
        verify(switchClient, never()).authenticate(any());
    }

    private void orderExists() {
        when(orders.findWithLockById(ORDER_ID)).thenReturn(Optional.of(order));
    }

    private Payment paymentIsSaved() {
        Payment payment = new Payment(order, MERCHANT_ID, CARD.pan());
        when(payments.save(any())).thenReturn(payment);
        when(payments.findWithLockByTransactionId(payment.getTransactionId())).thenReturn(Optional.of(payment));
        return payment;
    }

    private Payment waitingForOtp() {
        Payment payment = new Payment(order, MERCHANT_ID, CARD.pan());
        payment.otpRequired(AUTHENTICATION_ID);
        when(payments.findById(payment.getTransactionId())).thenReturn(Optional.of(payment));
        when(payments.findWithLockByTransactionId(payment.getTransactionId())).thenReturn(Optional.of(payment));
        return payment;
    }

    private static AuthenticationResponse otpAsked(Payment payment) {
        return new AuthenticationResponse(payment.getTransactionId(), AuthenticationResponse.Status.OTP_REQUIS,
                AUTHENTICATION_ID, null);
    }
}
