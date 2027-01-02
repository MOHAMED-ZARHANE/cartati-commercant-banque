package com.bankati.acquirer.web;

import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.matchingJsonPath;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.stream.IntStream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;

import com.bankati.acquirer.TestTokens;
import com.bankati.acquirer.client.RefundResponse;
import com.bankati.acquirer.service.PendingPaymentChecker;
import com.bankati.acquirer.service.RefundStore;
import com.fasterxml.jackson.databind.JsonNode;
import com.github.tomakehurst.wiremock.client.ResponseDefinitionBuilder;
import com.github.tomakehurst.wiremock.client.WireMock;

/** CFL-66 : rembourser tout ou une partie d'une vente de 199,90 DH, sans jamais rendre trop. */
class RefundTest extends MerchantTestBase {

    @Autowired
    private PendingPaymentChecker checker;
    @Autowired
    private RefundStore store;

    @Test
    void a_sale_is_refunded_in_two_parts() throws Exception {
        JsonNode sale = capturedSale();
        switchAnswers(REFUNDS, refunded("CAPTUREE"));
        UUID firstId = UUID.randomUUID();

        JsonNode partial = read(refund(sale, firstId, 5000).andExpect(status().isOk()));
        assertThat(partial.get("status").asText()).isEqualTo("CAPTUREE");
        assertThat(partial.get("refundedTotal").asLong()).isEqualTo(5000);
        assertThat(partial.get("refunds").get(0).get("status").asText()).isEqualTo("EFFECTUE");

        switchAnswers(REFUNDS, refunded("REMBOURSEE"));
        JsonNode full = read(refund(sale, UUID.randomUUID(), 14990).andExpect(status().isOk()));
        assertThat(full.get("status").asText()).isEqualTo("REMBOURSEE");
        assertThat(full.get("refundedTotal").asLong()).isEqualTo(19990);

        SWITCH.verify(1, postRequestedFor(urlEqualTo(REFUNDS))
                .withRequestBody(matchingJsonPath("$.refundId", equalTo(firstId.toString())))
                .withRequestBody(matchingJsonPath("$.transactionId", equalTo(sale.get("transactionId").asText())))
                .withRequestBody(matchingJsonPath("$.amount", equalTo("5000"))));
        JsonNode listed = read(asOwner("GET", SALES)).get("content").get(0);
        assertThat(listed.get("refunds")).hasSize(2);
        refund(sale, UUID.randomUUID(), 1).andExpect(status().isConflict());
    }

    @Test
    void two_clicks_refund_once() throws Exception {
        JsonNode sale = capturedSale();
        switchAnswers(REFUNDS, refunded("CAPTUREE"));
        UUID refundId = UUID.randomUUID();

        refund(sale, refundId, 5000).andExpect(status().isOk());
        refund(sale, refundId, 5000).andExpect(status().isOk()).andExpect(jsonPath("$.refundedTotal").value(5000));

        SWITCH.verify(1, postRequestedFor(urlEqualTo(REFUNDS)));
        refund(sale, refundId, 6000).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("IDEMPOTENCY_CONFLICT"));
    }

    @Test
    void the_client_never_gets_more_than_he_paid() throws Exception {
        JsonNode sale = capturedSale();
        refund(sale, UUID.randomUUID(), 19991).andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("REFUND_LIMIT_EXCEEDED"));
        SWITCH.verify(0, postRequestedFor(urlEqualTo(REFUNDS)));

        // Un remboursement sans réponse compte aussi : il a peut-être été fait
        switchAnswers(REFUNDS, notConfirmedYet());
        refund(sale, UUID.randomUUID(), 15000).andExpect(status().isOk());
        refund(sale, UUID.randomUUID(), 5000).andExpect(status().isUnprocessableEntity());
        refund(sale, UUID.randomUUID(), 4990).andExpect(status().isOk());
    }

    /** 5 demandes de 50 DH au même instant, sur une vente de 199,90 DH : 3 passent, jamais 4. */
    @Test
    void refunds_at_the_same_time_respect_the_limit() throws Exception {
        JsonNode sale = capturedSale();
        switchAnswers(REFUNDS, refunded("CAPTUREE").withFixedDelay(50));

        List<Integer> answers = atTheSameTime(5, () -> refund(sale, UUID.randomUUID(), 5000)
                .andReturn().getResponse().getStatus());

        assertThat(answers).containsExactlyInAnyOrder(200, 200, 200, 422, 422);
        assertThat(read(asOwner("GET", SALES)).get("content").get(0).get("refundedTotal").asLong()).isEqualTo(15000);
    }

    @Test
    void only_a_captured_sale_of_the_merchant_can_be_refunded() throws Exception {
        JsonNode notCaptured = acceptedSale();
        refund(notCaptured, UUID.randomUUID(), 5000).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("INVALID_TRANSITION"));

        JsonNode sale = capturedSale();
        send(sale, UUID.randomUUID(), "5000", TestTokens.of("CLIENT", OWNER)).andExpect(status().isForbidden());
        UUID otherMerchant = UUID.randomUUID();
        jdbc.update("insert into merchants (id, name) values (?, 'Autre boutique')", otherMerchant);
        jdbc.update("update payments set merchant_id = ?", otherMerchant);
        refund(sale, UUID.randomUUID(), 5000).andExpect(status().isNotFound());
        SWITCH.verify(0, postRequestedFor(urlEqualTo(REFUNDS)));
    }

    /** Montant décimal : 50.5 centimes n'existe pas, et 199.90 ne doit pas devenir 199. */
    @ParameterizedTest
    @ValueSource(strings = {"50.5", "199.90", "0", "-100", "null", "\"cent\""})
    void a_wrong_amount_is_refused(String amount) throws Exception {
        send(capturedSale(), UUID.randomUUID(), amount, TestTokens.of("COMMERCANT", OWNER))
                .andExpect(status().isBadRequest());

        SWITCH.verify(0, postRequestedFor(urlEqualTo(REFUNDS)));
    }

    @Test
    void a_refund_without_an_answer_is_sent_again_and_counted_once() throws Exception {
        JsonNode sale = capturedSale();
        switchAnswers(REFUNDS, WireMock.serverError());
        UUID refundId = UUID.randomUUID();

        JsonNode waiting = read(refund(sale, refundId, 5000).andExpect(status().isOk()));
        assertThat(waiting.get("refundedTotal").asLong()).isZero();
        assertThat(waiting.get("refunds").get(0).get("status").asText()).isEqualTo("EN_ATTENTE");

        switchAnswers(REFUNDS, refunded("CAPTUREE"));
        refundIsDue();
        checker.checkAll();
        checker.checkAll();

        assertThat(read(asOwner("GET", SALES)).get("content").get(0).get("refundedTotal").asLong()).isEqualTo(5000);
        assertThat(SWITCH.findAll(postRequestedFor(urlEqualTo(REFUNDS)))).hasSize(2)
                .extracting(request -> request.getBodyAsString()).containsOnly(
                        SWITCH.findAll(postRequestedFor(urlEqualTo(REFUNDS))).get(0).getBodyAsString());
    }

    /** La réponse au clic et celle du contrôle peuvent arriver toutes les deux : l'argent compte une seule fois. */
    @Test
    void the_same_answer_twice_is_counted_once() throws Exception {
        JsonNode sale = capturedSale();
        switchAnswers(REFUNDS, refunded("CAPTUREE"));
        UUID refundId = UUID.randomUUID();
        refund(sale, refundId, 5000);

        store.apply(new RefundResponse(refundId, UUID.fromString(sale.get("transactionId").asText()),
                RefundResponse.Status.CAPTUREE, LocalDate.of(2027, 1, 2)));

        assertThat(read(asOwner("GET", SALES)).get("content").get(0).get("refundedTotal").asLong()).isEqualTo(5000);
    }

    @Test
    void a_refund_refused_by_the_bank_can_be_asked_again() throws Exception {
        JsonNode sale = capturedSale();
        switchAnswers(REFUNDS, problem(409, "INVALID_TRANSITION"));

        JsonNode refused = read(refund(sale, UUID.randomUUID(), 19990).andExpect(status().isOk()));
        assertThat(refused.get("status").asText()).isEqualTo("CAPTUREE");
        assertThat(refused.get("refundedTotal").asLong()).isZero();
        assertThat(refused.get("refunds").get(0).get("status").asText()).isEqualTo("REFUSE");

        switchAnswers(REFUNDS, refunded("REMBOURSEE"));
        refund(sale, UUID.randomUUID(), 19990).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("REMBOURSEE"));
    }

    /** Un 404 sans code du switch vient peut-être d'un redémarrage : on ne sait pas, donc on attend. */
    @Test
    void an_unclear_error_is_not_a_refusal() throws Exception {
        JsonNode sale = capturedSale();
        for (ResponseDefinitionBuilder unclear : List.of(WireMock.notFound().withBody("<html>Not Found</html>"),
                problem(409, "IDEMPOTENCY_CONFLICT"), WireMock.aResponse().withStatus(503))) {
            switchAnswers(REFUNDS, unclear);
            JsonNode answer = read(refund(sale, UUID.randomUUID(), 100).andExpect(status().isOk()));
            assertThat(answer.get("refunds")).extracting(refund -> refund.get("status").asText())
                    .containsOnly("EN_ATTENTE");
        }
    }

    /** La dernière protection : la base refuse, même si le code Java a un bug. */
    @Test
    void database_refuses_to_give_back_too_much() throws Exception {
        capturedSale();

        for (String wrong : List.of("refunded_total = 199.91", "refunded_total = -1", "status = 'REMBOURSEE'")) {
            assertThatThrownBy(() -> jdbc.update("update payments set " + wrong))
                    .isInstanceOf(DataIntegrityViolationException.class);
        }
    }

    private JsonNode capturedSale() throws Exception {
        JsonNode sale = acceptedSale();
        switchAnswers(CAPTURES, captured());
        asOwner("POST", path(sale, "capture")).andExpect(jsonPath("$.status").value("CAPTUREE"));
        return sale;
    }

    private ResultActions refund(JsonNode sale, UUID refundId, long cents) throws Exception {
        return send(sale, refundId, Long.toString(cents), TestTokens.of("COMMERCANT", OWNER));
    }

    private ResultActions send(JsonNode sale, UUID refundId, String amount, String token) throws Exception {
        return mvc.perform(post(path(sale, "refunds")).header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"refundId\":\"" + refundId + "\",\"amount\":" + amount + "}"));
    }

    private void refundIsDue() {
        jdbc.update("update refunds set next_check_at = requested_at where status = 'EN_ATTENTE'");
    }

    private static ResponseDefinitionBuilder problem(int status, String code) {
        return WireMock.aResponse().withStatus(status).withHeader("Content-Type", "application/problem+json")
                .withBody("{\"title\":\"" + code + "\",\"status\":" + status + ",\"code\":\"" + code + "\"}");
    }

    private static List<Integer> atTheSameTime(int times, Callable<Integer> action) throws Exception {
        try (ExecutorService threads = Executors.newFixedThreadPool(times)) {
            List<Future<Integer>> answers = threads.invokeAll(
                    IntStream.range(0, times).mapToObj(i -> action).toList());
            return answers.stream().map(Future::resultNow).toList();
        }
    }
}
