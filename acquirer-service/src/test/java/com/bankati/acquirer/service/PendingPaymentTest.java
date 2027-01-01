package com.bankati.acquirer.service;

import static com.github.tomakehurst.wiremock.client.WireMock.anyRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.anyUrl;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.matchingJsonPath;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.annotation.DirtiesContext;

import com.bankati.acquirer.PaymentTestBase;
import com.bankati.acquirer.client.AuthorizationResponse;
import com.fasterxml.jackson.databind.JsonNode;
import com.github.tomakehurst.wiremock.client.WireMock;
import com.github.tomakehurst.wiremock.verification.LoggedRequest;

/** CFL-46 : un paiement sans réponse finit toujours par avoir un résultat, sans jamais être envoyé deux fois. */
class PendingPaymentTest extends PaymentTestBase {

    @Autowired
    private PendingPaymentChecker checker;
    @Autowired
    private PaymentStore store;

    @BeforeEach
    void onlyThePaymentsOfThisTest() {
        jdbc.update("delete from payments");
        switchAsksForOtp();
    }

    @Test
    void late_answer_is_found_without_sending_the_payment_again() throws Exception {
        JsonNode accepted = confirmWithoutAnswer();
        JsonNode refused = confirmWithoutAnswer();
        switchKnows(accepted, "\"status\":\"AUTORISEE\",\"authorizationCode\":\"A1B2C3\"");
        switchKnows(refused, "\"status\":\"REFUSEE\",\"refusalCode\":\"SOLDE_INSUFFISANT\"");
        timePasses(accepted, 6);
        timePasses(refused, 6);

        checker.checkAll();

        assertThat(find(accepted).get("status").asText()).isEqualTo("AUTORISEE");
        assertThat(find(accepted).get("authorizationCode").asText()).isEqualTo("A1B2C3");
        assertThat(find(refused).get("status").asText()).isEqualTo("REFUSEE");
        assertThat(find(refused).get("refusalCode").asText()).isEqualTo("SOLDE_INSUFFISANT");
        SWITCH.verify(2, postRequestedFor(urlEqualTo(AUTHORIZATIONS)));
        SWITCH.verify(0, postRequestedFor(urlEqualTo(CANCELLATIONS)));
    }

    @Test
    void payment_waits_while_the_switch_is_still_working() throws Exception {
        JsonNode payment = confirmWithoutAnswer();
        switchKnows(payment, "\"status\":\"EN_ATTENTE\"");
        timePasses(payment, 60);

        checker.checkAll();

        assertStatus(payment, "EN_ATTENTE");
        SWITCH.verify(0, postRequestedFor(urlEqualTo(CANCELLATIONS)));
    }

    @Test
    @DirtiesContext(methodMode = DirtiesContext.MethodMode.BEFORE_METHOD)
    void token_service_404_keeps_payment_pending_without_requesting_cancellation() throws Exception {
        String tokenPath = "/api/auth/service-token";
        // Force token renewal for the status check and start with an empty token cache.
        SWITCH.stubFor(WireMock.post(tokenPath).willReturn(WireMock.okJson(
                "{\"accessToken\":\"test-access-token\",\"tokenType\":\"Bearer\",\"expiresIn\":30}")));
        JsonNode payment = confirmWithoutAnswer();
        UUID id = UUID.fromString(payment.get("transactionId").asText());
        timePasses(payment, 60);
        SWITCH.resetRequests();
        SWITCH.stubFor(WireMock.post(tokenPath).willReturn(WireMock.notFound()));

        checker.checkAll();

        assertStatus(payment, "EN_ATTENTE");
        assertThat(jdbc.queryForObject("select cancellation_requested_at is not null from payments where transaction_id = ?",
                Boolean.class, id)).isFalse();
        SWITCH.verify(1, postRequestedFor(urlEqualTo(tokenPath)));
        SWITCH.verify(0, WireMock.getRequestedFor(urlEqualTo("/internal/transactions/" + id)));
        SWITCH.verify(0, postRequestedFor(urlEqualTo(CANCELLATIONS)));
    }

    /** Le switch répond 404 : il n'a jamais reçu le paiement. On attend 12 s, car la demande est peut-être en route. */
    @Test
    void payment_unknown_to_the_switch_is_cancelled_after_12_seconds() throws Exception {
        JsonNode payment = confirmWithoutAnswer();
        switchAnswers(CANCELLATIONS, cancelled());
        timePasses(payment, 6);
        checker.checkAll();
        assertStatus(payment, "EN_ATTENTE");
        SWITCH.verify(0, postRequestedFor(urlEqualTo(CANCELLATIONS)));

        timePasses(payment, 7);
        checker.checkAll();

        assertStatus(payment, "ANNULEE");
        verifyCancelledOnce(payment, "TIMEOUT");
    }

    @Test
    void payment_is_cancelled_when_the_otp_page_never_comes() throws Exception {
        switchAnswers(AUTHENTICATIONS, WireMock.serverError());
        switchAnswers(CANCELLATIONS, cancelled());
        JsonNode payment = pay(createOrder(1));
        timePasses(payment, 13);

        checker.checkAll();

        assertStatus(payment, "ANNULEE");
        verifyCancelledOnce(payment, "TIMEOUT");
    }

    @Test
    void payment_is_cancelled_when_the_client_leaves_for_10_minutes() throws Exception {
        switchAnswers(CANCELLATIONS, cancelled());
        JsonNode payment = pay(createOrder(1));
        timePasses(payment, 590);
        checker.checkAll();
        assertStatus(payment, "EN_ATTENTE");

        timePasses(payment, 11);
        checker.checkAll();

        assertStatus(payment, "ANNULEE");
        verifyCancelledOnce(payment, "ABANDON_CLIENT");
    }

    /** Tout est lu en base : c'est aussi ce qui se passe après un redémarrage de notre service. */
    @Test
    void cancellation_is_sent_again_until_the_switch_confirms() throws Exception {
        JsonNode payment = pay(createOrder(1));
        switchAnswers(CANCELLATIONS, WireMock.serverError());
        timePasses(payment, 601);
        checker.checkAll();
        assertStatus(payment, "EN_ATTENTE");

        // Le client revient trop tard : son code ne doit plus rien envoyer
        assertThat(find(payment).has("otpUrl")).isFalse();
        assertThat(confirm(payment).get("status").asText()).isEqualTo("EN_ATTENTE");
        SWITCH.verify(0, postRequestedFor(urlEqualTo(AUTHORIZATIONS)));

        switchAnswers(CANCELLATIONS, cancelled());
        timePasses(payment, 6);
        checker.checkAll();

        assertStatus(payment, "ANNULEE");
        List<LoggedRequest> sent = SWITCH.findAll(postRequestedFor(urlEqualTo(CANCELLATIONS)));
        assertThat(sent).hasSize(2);
        assertThat(sent.get(1).getBodyAsString()).isEqualTo(sent.get(0).getBodyAsString());
    }

    @Test
    void acceptance_after_the_cancellation_is_ignored() throws Exception {
        JsonNode payment = confirmWithoutAnswer();
        UUID id = UUID.fromString(payment.get("transactionId").asText());
        store.requestCancellation(id);

        store.apply(new AuthorizationResponse(id, AuthorizationResponse.Status.AUTORISEE, "A1B2C3", null));

        assertStatus(payment, "EN_ATTENTE");
    }

    /** Une banque peut avoir refusé avant l'annulation : on montre le vrai refus au client. */
    @Test
    void cancellation_of_a_refused_payment_shows_the_refusal() throws Exception {
        JsonNode payment = pay(createOrder(1));
        switchAnswers(CANCELLATIONS, WireMock.okJson("{" + SAME_ID
                + ",\"status\":\"REFUSEE\",\"refusalCode\":\"CARTE_BLOQUEE\",\"transactionKnown\":true}"));
        timePasses(payment, 601);

        checker.checkAll();

        assertStatus(payment, "REFUSEE");
        assertThat(find(payment).get("refusalCode").asText()).isEqualTo("CARTE_BLOQUEE");
    }

    @Test
    void nothing_is_sent_before_the_right_time() throws Exception {
        JsonNode finished = confirmWithoutAnswer();
        switchKnows(finished, "\"status\":\"ANNULEE\"");
        timePasses(finished, 6);
        checker.checkAll();
        assertStatus(finished, "ANNULEE");
        pay(createOrder(1));
        SWITCH.resetRequests();

        timePasses(finished, 3600);
        checker.checkAll();

        SWITCH.verify(0, anyRequestedFor(anyUrl()));
    }

    /** Le client a tapé son code, puis la réponse du switch se perd. */
    private JsonNode confirmWithoutAnswer() throws Exception {
        switchAnswers(AUTHORIZATIONS, WireMock.serverError());
        JsonNode payment = confirm(pay(createOrder(1)));
        assertThat(payment.get("status").asText()).isEqualTo("EN_ATTENTE");
        return payment;
    }

    private void assertStatus(JsonNode payment, String expected) throws Exception {
        assertThat(find(payment).get("status").asText()).isEqualTo(expected);
    }

    private static void verifyCancelledOnce(JsonNode payment, String reason) {
        SWITCH.verify(1, postRequestedFor(urlEqualTo(CANCELLATIONS))
                .withRequestBody(matchingJsonPath("$.transactionId", equalTo(payment.get("transactionId").asText())))
                .withRequestBody(matchingJsonPath("$.reason", equalTo(reason))));
    }
}
