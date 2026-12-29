package com.bankati.acquirer.web;

import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.matchingJsonPath;
import static com.github.tomakehurst.wiremock.client.WireMock.notMatching;
import static com.github.tomakehurst.wiremock.client.WireMock.okJson;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;

import com.bankati.acquirer.PaymentTestBase;
import com.fasterxml.jackson.databind.JsonNode;
import com.github.tomakehurst.wiremock.client.ResponseDefinitionBuilder;
import com.github.tomakehurst.wiremock.client.WireMock;
import com.github.tomakehurst.wiremock.http.Fault;

/** Paiement complet, du navigateur jusqu'au switch. */
@ExtendWith(OutputCaptureExtension.class)
class PaymentIntegrationTest extends PaymentTestBase {

    @Autowired
    private JdbcTemplate jdbc;

    @Test
    void payment_is_accepted_after_the_otp() throws Exception {
        switchAsksForOtp();
        switchAnswers(AUTHORIZATIONS, accepted());

        JsonNode payment = pay(createOrder(2));
        assertThat(payment.get("status").asText()).isEqualTo("EN_ATTENTE");
        assertThat(payment.get("otpUrl").asText()).endsWith("/otp/" + AUTHENTICATION_ID);
        assertThat(payment.get("maskedPan").asText()).isEqualTo("999901******0011");

        JsonNode confirmed = confirm(payment);
        assertThat(confirmed.get("status").asText()).isEqualTo("AUTORISEE");
        assertThat(confirmed.get("authorizationCode").asText()).isEqualTo("A1B2C3");
        assertThat(confirmed.has("otpUrl")).isFalse();

        // Le même transactionId dans les deux messages, le montant en centimes, et la carte une seule fois
        String id = payment.get("transactionId").asText();
        SWITCH.verify(1, postRequestedFor(urlEqualTo(AUTHENTICATIONS))
                .withRequestBody(matchingJsonPath("$.transactionId", equalTo(id)))
                .withRequestBody(matchingJsonPath("$.amount", equalTo("39980")))
                .withRequestBody(matchingJsonPath("$.card.pan", equalTo(PAN))));
        SWITCH.verify(1, postRequestedFor(urlEqualTo(AUTHORIZATIONS))
                .withRequestBody(matchingJsonPath("$.transactionId", equalTo(id)))
                .withRequestBody(matchingJsonPath("$.payment.authenticationId", equalTo(AUTHENTICATION_ID)))
                .withRequestBody(notMatching(".*" + PAN + ".*")));
    }

    @Test
    void payment_is_refused_with_the_code_of_the_bank() throws Exception {
        switchAsksForOtp();
        switchAnswers(AUTHORIZATIONS, refused("SOLDE_INSUFFISANT"));

        JsonNode payment = confirm(pay(createOrder(1)));

        assertThat(payment.get("status").asText()).isEqualTo("REFUSEE");
        assertThat(payment.get("refusalCode").asText()).isEqualTo("SOLDE_INSUFFISANT");
    }

    @Test
    void payment_stays_pending_when_the_switch_is_too_slow() throws Exception {
        switchAsksForOtp();
        switchAnswers(AUTHORIZATIONS, accepted().withFixedDelay(1500));

        JsonNode payment = pay(createOrder(1));
        assertThat(confirm(payment).get("status").asText()).isEqualTo("EN_ATTENTE");

        // Un deuxième clic ne renvoie pas l'autorisation : la première a peut-être réussi
        assertThat(confirm(payment).get("status").asText()).isEqualTo("EN_ATTENTE");
        SWITCH.verify(1, postRequestedFor(urlEqualTo(AUTHORIZATIONS)));
    }

    @Test
    void payment_stays_pending_when_the_answer_is_not_clear() throws Exception {
        ResponseDefinitionBuilder[] unclearAnswers = {
                WireMock.aResponse().withFault(Fault.CONNECTION_RESET_BY_PEER),
                WireMock.serverError(),
                WireMock.aResponse().withStatus(202).withHeader("Content-Type", "application/json")
                        .withBody("{" + SAME_ID + ",\"status\":\"EN_ATTENTE\"}"),
                okJson("{\"transactionId\":\"" + UUID.randomUUID() + "\",\"status\":\"REFUSEE\"}"),
                okJson("{" + SAME_ID + "}")
        };
        for (ResponseDefinitionBuilder answer : unclearAnswers) {
            switchAnswers(AUTHENTICATIONS, answer);
            assertThat(pay(createOrder(1)).get("status").asText()).isEqualTo("EN_ATTENTE");
        }
    }

    @Test
    void second_click_gives_the_same_payment() throws Exception {
        switchAsksForOtp();
        String orderId = createOrder(1);

        String first = pay(orderId).get("transactionId").asText();
        String second = pay(orderId).get("transactionId").asText();

        assertThat(second).isEqualTo(first);
        SWITCH.verify(1, postRequestedFor(urlEqualTo(AUTHENTICATIONS)));
    }

    @Test
    void new_try_after_a_refusal_has_a_new_transaction_id() throws Exception {
        String orderId = createOrder(1);
        switchAnswers(AUTHENTICATIONS, refused("CARTE_INVALIDE"));
        JsonNode refused = pay(orderId);
        assertThat(refused.get("status").asText()).isEqualTo("REFUSEE");

        switchAsksForOtp();
        JsonNode retry = pay(orderId);

        assertThat(retry.get("transactionId").asText()).isNotEqualTo(refused.get("transactionId").asText());
        assertThat(retry.get("status").asText()).isEqualTo("EN_ATTENTE");
    }

    @Test
    void card_is_never_saved_or_logged(CapturedOutput output) throws Exception {
        switchAsksForOtp();
        JsonNode payment = pay(createOrder(1));

        // On vérifie d'abord que les messages sont bien dans les logs, sinon le test ne prouve rien
        assertThat(output).contains("CardRequest[masqué]").contains("Card[masqué]")
                .contains("[" + payment.get("transactionId").asText() + "]")
                .doesNotContain(PAN).doesNotContain("cvv=");
        assertThat(jdbc.queryForList("select * from payments").toString()).contains("999901******0011")
                .doesNotContain(PAN);
    }

    @Test
    void confirm_is_impossible_before_the_bank_asks_for_a_code() throws Exception {
        switchAnswers(AUTHENTICATIONS, WireMock.serverError());
        String id = pay(createOrder(1)).get("transactionId").asText();

        mvc.perform(post("/api/shop/payments/{id}/confirm", id))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("INVALID_TRANSITION"));
    }

    @Test
    void wrong_requests_are_rejected() throws Exception {
        String product = firstProductId();
        String[] wrongOrders = {
                "{\"lines\":[]}",
                "{\"lines\":[{\"productId\":\"" + product + "\",\"quantity\":0}]}",
                "{\"lines\":[{\"productId\":\"" + product + "\",\"quantity\":1.5}]}",
                "{\"lines\":[{\"productId\":\"" + product + "\",\"quantity\":1,\"price\":1}]}"
        };
        for (String order : wrongOrders) {
            mvc.perform(post("/api/shop/orders").contentType(MediaType.APPLICATION_JSON).content(order))
                    .andExpect(status().isBadRequest());
        }
        String orderId = createOrder(1);
        mvc.perform(post("/api/shop/orders/{id}/payments", orderId).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"pan\":\"999901\",\"expiry\":\"2029-13\",\"cvv\":\"12\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.pan").exists())
                .andExpect(jsonPath("$.errors.expiry").exists())
                .andExpect(jsonPath("$.errors.cvv").exists());
        mvc.perform(get("/api/shop/orders/{id}", UUID.randomUUID()))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("UNKNOWN_RESOURCE"));
        mvc.perform(get("/api/shop/payments/abc"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
    }
}
