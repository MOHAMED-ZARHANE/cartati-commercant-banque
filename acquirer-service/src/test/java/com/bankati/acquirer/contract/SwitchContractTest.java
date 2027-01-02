package com.bankati.acquirer.contract;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import com.atlassian.oai.validator.model.SimpleRequest;
import com.atlassian.oai.validator.model.SimpleResponse;
import com.bankati.acquirer.PaymentTestBase;
import com.bankati.acquirer.service.PaymentStore;
import com.bankati.acquirer.service.PendingPaymentChecker;
import com.bankati.acquirer.service.RefundStore;
import com.fasterxml.jackson.databind.JsonNode;
import com.github.tomakehurst.wiremock.client.WireMock;
import com.github.tomakehurst.wiremock.stubbing.ServeEvent;
import com.github.tomakehurst.wiremock.verification.LoggedRequest;

/**
 * Compare les messages que nous envoyons vraiment avec le contrat de l'équipe B (switch-api.yaml).
 * Les réponses du faux switch sont vérifiées aussi, sinon nos tests pourraient mentir.
 */
class SwitchContractTest extends PaymentTestBase {

    private static final Contract SWITCH_API = new Contract("switch-api.yaml");

    @Autowired
    private PendingPaymentChecker checker;
    @Autowired
    private PaymentStore store;
    @Autowired
    private RefundStore refunds;

    @Test
    void messages_of_an_accepted_payment_respect_the_contract() throws Exception {
        switchAsksForOtp();
        switchAnswers(AUTHORIZATIONS, accepted());
        confirm(pay(createOrder(3)));

        checkMessages(2);
    }

    @Test
    void messages_of_a_refused_payment_respect_the_contract() throws Exception {
        switchAsksForOtp();
        switchAnswers(AUTHORIZATIONS, refused("OTP_INVALIDE"));
        confirm(pay(createOrder(1)));

        checkMessages(2);
    }

    @Test
    void messages_after_a_lost_answer_respect_the_contract() throws Exception {
        deletePayments();
        switchAsksForOtp();
        switchAnswers(AUTHORIZATIONS, WireMock.aResponse().withStatus(202)
                .withHeader("Content-Type", "application/json").withBody("{" + SAME_ID + ",\"status\":\"EN_ATTENTE\"}"));
        switchAnswers(CANCELLATIONS, cancelled());
        JsonNode known = pay(createOrder(1));
        JsonNode abandoned = pay(createOrder(1));
        confirm(known);
        switchKnows(known, "\"status\":\"AUTORISEE\",\"authorizationCode\":\"A1B2C3\"");
        timePasses(known, 6);
        timePasses(abandoned, 601);

        checker.checkAll();

        // 2 authentifications, 1 autorisation, 1 lecture chez le switch et 1 annulation
        checkMessages(5);
    }

    /** Le switch n'a pas répondu la première fois : le contrôle renvoie l'encaissement et l'annulation. */
    @Test
    void messages_of_the_merchant_respect_the_contract() throws Exception {
        deletePayments();
        JsonNode captured = acceptedSale();
        JsonNode cancelled = acceptedSale();
        SWITCH.resetRequests();
        switchAnswers(CAPTURES, notConfirmedYet());
        switchAnswers(CANCELLATIONS, cancelled());
        store.requestCapture(MERCHANT_ID, UUID.fromString(captured.get("transactionId").asText()));
        store.requestCancellationByMerchant(MERCHANT_ID, UUID.fromString(cancelled.get("transactionId").asText()));
        timePasses(captured, 13);
        timePasses(cancelled, 13);
        checker.checkAll();
        switchAnswers(CAPTURES, captured());
        timePasses(captured, 6);

        checker.checkAll();

        switchAnswers(REFUNDS, refunded("CAPTUREE"));
        refunds.open(MERCHANT_ID, UUID.fromString(captured.get("transactionId").asText()), UUID.randomUUID(),
                new BigDecimal("50.00"));
        jdbc.update("update refunds set next_check_at = requested_at");
        checker.checkAll();

        // 1 annulation, 1 encaissement pas confirmé, le même encaissement confirmé, puis 1 remboursement
        checkMessages(4);
        assertThat(find(captured).get("status").asText()).isEqualTo("CAPTUREE");
        assertThat(find(cancelled).get("status").asText()).isEqualTo("ANNULEE");
    }

    private static void checkMessages(int expected) {
        List<ServeEvent> messages = SWITCH.getAllServeEvents().stream()
                .filter(message -> message.getRequest().getUrl().startsWith("/internal/"))
                .toList();
        assertThat(messages).hasSize(expected);
        for (ServeEvent message : messages) {
            LoggedRequest sent = message.getRequest();
            assertThat(sent.getHeader("Authorization")).isEqualTo("Bearer test-access-token");
            SimpleRequest.Builder request = new SimpleRequest.Builder(sent.getMethod().value(), sent.getUrl())
                    .withHeader("X-Correlation-Id", sent.getHeader("X-Correlation-Id"));
            if (!sent.getBodyAsString().isEmpty()) {
                request.withContentType(sent.contentTypeHeader().firstValue()).withBody(sent.getBodyAsString());
            }
            SWITCH_API.check(request.build(), SimpleResponse.Builder.status(message.getResponse().getStatus())
                    .withContentType("application/json")
                    .withBody(message.getResponse().getBodyAsString())
                    .build());
        }
    }
}
