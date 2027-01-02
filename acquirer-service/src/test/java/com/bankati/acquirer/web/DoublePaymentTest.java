package com.bankati.acquirer.web;

import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;

import com.bankati.acquirer.PaymentTestBase;
import com.bankati.acquirer.domain.Payment;
import com.bankati.acquirer.repository.PaymentRepository;
import com.bankati.acquirer.repository.PurchaseOrderRepository;
import com.fasterxml.jackson.databind.JsonNode;
import com.github.tomakehurst.wiremock.client.WireMock;

/** CFL-47 : la même demande peut arriver plusieurs fois, le client ne paie qu'une fois. */
class DoublePaymentTest extends PaymentTestBase {

    private static final int REQUESTS = 10;

    @Autowired
    private PaymentRepository payments;
    @Autowired
    private PurchaseOrderRepository orders;

    @Test
    void ten_requests_at_the_same_time_make_one_payment() throws Exception {
        switchAsksForOtp();
        String orderId = createOrder(1);

        List<JsonNode> answers = atTheSameTime(() -> pay(orderId));

        assertThat(answers).extracting(answer -> answer.get("transactionId").asText()).containsOnly(
                answers.get(0).get("transactionId").asText());
        assertThat(jdbc.queryForObject("select count(*) from payments where order_id = ?", Integer.class,
                UUID.fromString(orderId))).isEqualTo(1);
        SWITCH.verify(1, postRequestedFor(urlEqualTo(AUTHENTICATIONS)));
    }

    @Test
    void ten_confirmations_at_the_same_time_send_one_authorization() throws Exception {
        switchAsksForOtp();
        switchAnswers(AUTHORIZATIONS, accepted().withFixedDelay(200));
        JsonNode payment = pay(createOrder(1));

        atTheSameTime(() -> confirm(payment));

        assertThat(find(payment).get("status").asText()).isEqualTo("AUTORISEE");
        SWITCH.verify(1, postRequestedFor(urlEqualTo(AUTHORIZATIONS)));
    }

    /** La dernière protection : ici on contourne le verrou exprès, comme le ferait un bug. */
    @Test
    void database_refuses_a_second_active_payment() throws Exception {
        switchAsksForOtp();
        String orderId = createOrder(1);
        pay(orderId);
        Payment second = new Payment(orders.findById(UUID.fromString(orderId)).orElseThrow(), MERCHANT_ID, PAN);

        assertThatThrownBy(() -> payments.saveAndFlush(second)).isInstanceOf(DataIntegrityViolationException.class);
    }

    /** 409 : le switch connaît déjà ce transactionId avec un autre contenu. Ce n'est pas un accord. */
    @Test
    void conflict_is_not_an_acceptance() throws Exception {
        switchAsksForOtp();
        switchAnswers(AUTHORIZATIONS, WireMock.aResponse().withStatus(409)
                .withHeader("Content-Type", "application/problem+json").withBody("{\"code\":\"IDEMPOTENCY_CONFLICT\"}"));

        JsonNode payment = confirm(pay(createOrder(1)));

        assertThat(payment.get("status").asText()).isEqualTo("EN_ATTENTE");
        SWITCH.verify(1, postRequestedFor(urlEqualTo(AUTHORIZATIONS)));
    }

    /** Lance dix fois la même action. Le départ est donné quand tous les threads sont prêts. */
    private static List<JsonNode> atTheSameTime(Callable<JsonNode> action) throws Exception {
        CountDownLatch ready = new CountDownLatch(REQUESTS);
        CountDownLatch start = new CountDownLatch(1);
        try (ExecutorService threads = Executors.newFixedThreadPool(REQUESTS)) {
            List<Future<JsonNode>> futures = new ArrayList<>();
            for (int i = 0; i < REQUESTS; i++) {
                futures.add(threads.submit(() -> {
                    ready.countDown();
                    start.await();
                    return action.call();
                }));
            }
            ready.await();
            start.countDown();
            List<JsonNode> answers = new ArrayList<>();
            for (Future<JsonNode> future : futures) {
                answers.add(future.get());
            }
            return answers;
        }
    }
}
