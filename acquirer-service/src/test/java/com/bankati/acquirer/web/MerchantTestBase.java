package com.bankati.acquirer.web;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;

import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.springframework.http.HttpMethod;
import org.springframework.test.web.servlet.ResultActions;

import com.bankati.acquirer.PaymentTestBase;
import com.bankati.acquirer.TestTokens;
import com.fasterxml.jackson.databind.JsonNode;

/** Un commerçant connecté, propriétaire de la boutique. */
abstract class MerchantTestBase extends PaymentTestBase {

    protected static final UUID OWNER = UUID.randomUUID();
    protected static final String SALES = "/api/merchants/me/payments";

    @BeforeEach
    void ownerOfTheShop() {
        jdbc.update("delete from payments");
        jdbc.update("update merchants set owner_user_id = ? where id = ?", OWNER, MERCHANT_ID);
    }

    protected ResultActions call(String method, String path, String token) throws Exception {
        return mvc.perform(request(HttpMethod.valueOf(method), path).header("Authorization", "Bearer " + token));
    }

    protected ResultActions asOwner(String method, String path) throws Exception {
        return call(method, path, TestTokens.of("COMMERCANT", OWNER));
    }

    protected static String path(JsonNode sale, String action) {
        return SALES + "/" + sale.get("transactionId").asText() + "/" + action;
    }

    protected JsonNode read(ResultActions answer) throws Exception {
        return read(answer.andReturn().getResponse().getContentAsByteArray());
    }
}
