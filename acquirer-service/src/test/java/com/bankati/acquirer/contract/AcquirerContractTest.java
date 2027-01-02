package com.bankati.acquirer.contract;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;

import java.nio.charset.StandardCharsets;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.mock.web.MockHttpServletResponse;

import com.atlassian.oai.validator.model.Request;
import com.atlassian.oai.validator.model.SimpleRequest;
import com.atlassian.oai.validator.model.SimpleResponse;
import com.bankati.acquirer.PaymentTestBase;
import com.bankati.acquirer.TestTokens;
import com.fasterxml.jackson.databind.JsonNode;
import com.github.tomakehurst.wiremock.client.WireMock;

/** Compare les réponses de notre service avec notre propre contrat (acquirer-api.yaml), utilisé par la boutique. */
class AcquirerContractTest extends PaymentTestBase {

    private static final Contract ACQUIRER_API = new Contract("acquirer-api.yaml");

    /** Vide pour la boutique, qui n'a pas besoin de connexion. */
    private String token;

    @Test
    void shop_answers_respect_the_contract() throws Exception {
        switchAsksForOtp();
        switchAnswers(AUTHORIZATIONS, accepted());

        String product = call(200, "GET", "/api/shop/products", null).get(0).get("id").asText();
        String order = call(201, "POST", "/api/shop/orders",
                "{\"lines\":[{\"productId\":\"" + product + "\",\"quantity\":2}]}").get("id").asText();
        call(200, "GET", "/api/shop/orders/" + order, null);

        JsonNode payment = call(200, "POST", "/api/shop/orders/" + order + "/payments", CARD);
        String path = "/api/shop/payments/" + payment.get("transactionId").asText();
        assertThat(call(200, "GET", path, null).has("otpUrl")).isTrue();
        assertThat(call(200, "POST", path + "/confirm", null).get("status").asText()).isEqualTo("AUTORISEE");
    }

    @Test
    void errors_respect_the_contract() throws Exception {
        String unknown = UUID.randomUUID().toString();
        call(404, "GET", "/api/shop/orders/" + unknown, null);
        call(404, "GET", "/api/shop/payments/" + unknown, null);
        call(404, "POST", "/api/shop/orders",
                "{\"lines\":[{\"productId\":\"" + unknown + "\",\"quantity\":1}]}");

        // Le switch ne répond pas : la banque n'a pas demandé de code, donc confirmer est impossible
        switchAnswers(AUTHENTICATIONS, WireMock.serverError());
        String id = pay(createOrder(1)).get("transactionId").asText();
        call(409, "POST", "/api/shop/payments/" + id + "/confirm", null);
    }

    @Test
    void merchant_answers_respect_the_contract() throws Exception {
        UUID owner = UUID.randomUUID();
        String owned = "{\"userId\":\"" + owner + "\"}";
        token = TestTokens.of("ADMIN", UUID.randomUUID());
        call(200, "PUT", "/api/merchants/" + MERCHANT_ID + "/owner", owned);
        call(404, "PUT", "/api/merchants/" + UUID.randomUUID() + "/owner", owned);
        call(403, "GET", "/api/merchants/me/payments", null);

        token = TestTokens.of("COMMERCANT", owner);
        switchAnswers(CAPTURES, notConfirmedYet());
        String waiting = "/api/merchants/me/payments/" + acceptedSale().get("transactionId").asText();
        assertThat(call(200, "POST", waiting + "/capture", null).has("pendingAction")).isTrue();
        call(409, "POST", waiting + "/cancel", null);
        switchAnswers(CAPTURES, captured());
        call(200, "POST", waiting + "/capture", null);
        switchAnswers(REFUNDS, refunded("CAPTUREE"));
        String refund = "{\"refundId\":\"" + UUID.randomUUID() + "\",\"amount\":%d}";
        assertThat(call(200, "POST", waiting + "/refunds", refund.formatted(5000)).get("refunds")).hasSize(1);
        call(409, "POST", waiting + "/refunds", refund.formatted(6000));
        call(422, "POST", waiting + "/refunds", "{\"refundId\":\"" + UUID.randomUUID() + "\",\"amount\":19990}");
        switchAnswers(CANCELLATIONS, cancelled());
        call(200, "POST", "/api/merchants/me/payments/" + acceptedSale().get("transactionId").asText() + "/cancel",
                null);
        call(200, "GET", "/api/merchants/me/payments", null);

        token = TestTokens.expired(owner);
        call(401, "GET", "/api/merchants/me/payments", null);
    }

    private JsonNode call(int expectedStatus, String method, String path, String body) throws Exception {
        var builder = request(HttpMethod.valueOf(method), path);
        var sent = new SimpleRequest.Builder(Request.Method.valueOf(method), path);
        if (token != null) {
            builder.header("Authorization", "Bearer " + token);
            sent.withAuthorization("Bearer " + token);
        }
        if (body != null) {
            builder.contentType("application/json").content(body);
            sent.withContentType("application/json").withBody(body);
        }
        MockHttpServletResponse response = mvc.perform(builder).andReturn().getResponse();
        assertThat(response.getStatus()).isEqualTo(expectedStatus);

        String answer = response.getContentAsString(StandardCharsets.UTF_8);
        ACQUIRER_API.check(sent.build(), SimpleResponse.Builder.status(expectedStatus)
                .withContentType(response.getContentType()).withBody(answer).build());
        return objectMapper.readTree(answer);
    }
}
