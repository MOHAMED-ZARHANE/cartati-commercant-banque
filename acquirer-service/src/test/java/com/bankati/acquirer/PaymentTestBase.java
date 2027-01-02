package com.bankati.acquirer;

import static com.github.tomakehurst.wiremock.client.WireMock.okJson;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.github.tomakehurst.wiremock.WireMockServer;
import com.github.tomakehurst.wiremock.client.ResponseDefinitionBuilder;
import com.github.tomakehurst.wiremock.client.WireMock;

/**
 * Base des tests qui lancent tout le service, avec WireMock à la place du switch de l'équipe B.
 * Une classe de test l'étend, puis utilise createOrder, pay et confirm.
 */
// DEBUG : c'est là que Spring écrit le contenu des messages, donc là qu'une carte pourrait fuir
@SpringBootTest(properties = "logging.level.org.springframework.web=DEBUG")
@AutoConfigureMockMvc
@ActiveProfiles("test")
public abstract class PaymentTestBase {

    protected static final String AUTHENTICATIONS = "/internal/authentications";
    protected static final String AUTHORIZATIONS = "/internal/authorizations";
    protected static final String CANCELLATIONS = "/internal/cancellations";
    protected static final String CAPTURES = "/internal/captures";
    protected static final String REFUNDS = "/internal/refunds";
    /** Le commerçant de application.yml, créé par V4__espace_commercant.sql. */
    protected static final UUID MERCHANT_ID = UUID.fromString("a0000000-0000-4000-8000-000000000001");
    protected static final String AUTHENTICATION_ID = "2b7e1516-28ae-42a6-8bf7-158809cf4f3c";
    protected static final String PAN = "9999010000000011";
    protected static final String CARD = "{\"pan\":\"" + PAN + "\",\"expiry\":\"2029-05\",\"cvv\":\"739\"}";
    /** Le switch répète le transactionId reçu. */
    protected static final String SAME_ID = "\"transactionId\":\"{{jsonPath request.body '$.transactionId'}}\"";

    /** Un seul faux switch pour toutes les classes : Spring garde la même application, donc la même adresse. */
    protected static final WireMockServer SWITCH =
            new WireMockServer(wireMockConfig().dynamicPort().globalTemplating(true));

    static {
        SWITCH.start();
    }

    @Autowired
    protected MockMvc mvc;
    @Autowired
    protected ObjectMapper objectMapper;
    @Autowired
    protected JdbcTemplate jdbc;

    @DynamicPropertySource
    static void switchUrl(DynamicPropertyRegistry registry) {
        registry.add("bankati.switch.url", SWITCH::baseUrl);
        registry.add("bankati.user-service.url", SWITCH::baseUrl);
        registry.add("bankati.service-client.secret", () -> "test-service-credential");
    }

    @BeforeEach
    void resetSwitch() {
        SWITCH.resetAll();
        SWITCH.stubFor(WireMock.post("/api/auth/service-token")
                .willReturn(okJson("{\"accessToken\":\"test-access-token\",\"tokenType\":\"Bearer\",\"expiresIn\":300}")));
        SWITCH.stubFor(WireMock.get("/.well-known/jwks.json").willReturn(okJson(TestTokens.PUBLIC_KEYS)));
    }

    protected static void switchAnswers(String path, ResponseDefinitionBuilder answer) {
        SWITCH.stubFor(WireMock.post(path).withHeader("Authorization", WireMock.equalTo("Bearer test-access-token")).willReturn(answer));
    }

    protected static void switchAsksForOtp() {
        switchAnswers(AUTHENTICATIONS, okJson("{" + SAME_ID + ",\"status\":\"OTP_REQUIS\",\"authenticationId\":\""
                + AUTHENTICATION_ID + "\",\"expiresAt\":\"2026-12-29T10:18:30Z\"}"));
    }

    protected static ResponseDefinitionBuilder accepted() {
        return okJson("{" + SAME_ID + ",\"status\":\"AUTORISEE\",\"authorizationCode\":\"A1B2C3\","
                + "\"decidedAt\":\"2026-12-29T10:15:30Z\"}");
    }

    protected static ResponseDefinitionBuilder refused(String code) {
        return okJson("{" + SAME_ID + ",\"status\":\"REFUSEE\",\"refusalCode\":\"" + code + "\","
                + "\"decidedAt\":\"2026-12-29T10:15:30Z\"}");
    }

    /** L'état d'un paiement chez le switch. */
    protected static void switchKnows(JsonNode payment, String fields) {
        String id = payment.get("transactionId").asText();
        SWITCH.stubFor(WireMock.get("/internal/transactions/" + id).willReturn(okJson("{\"transactionId\":\"" + id
                + "\"," + fields + ",\"refundedTotal\":0,\"updatedAt\":\"2026-12-31T10:15:30Z\"}")));
    }

    protected static ResponseDefinitionBuilder cancelled() {
        return okJson("{" + SAME_ID + ",\"status\":\"ANNULEE\",\"transactionKnown\":true}");
    }

    protected static ResponseDefinitionBuilder captured() {
        return okJson("{" + SAME_ID + ",\"status\":\"CAPTUREE\",\"clearingDate\":\"2027-01-02\"}");
    }

    /** Le remboursement est fait. transactionStatus dit si toute la vente est remboursée. */
    protected static ResponseDefinitionBuilder refunded(String transactionStatus) {
        return okJson("{\"refundId\":\"{{jsonPath request.body '$.refundId'}}\"," + SAME_ID
                + ",\"transactionStatus\":\"" + transactionStatus
                + "\",\"refundedTotal\":{{jsonPath request.body '$.amount'}},\"clearingDate\":\"2027-01-02\"}");
    }

    /** 202 : le switch a noté la demande, mais la banque C n'a pas encore confirmé. */
    protected static ResponseDefinitionBuilder notConfirmedYet() {
        return WireMock.aResponse().withStatus(202).withHeader("Content-Type", "application/json")
                .withBody("{" + SAME_ID + ",\"status\":\"EN_ATTENTE\"}");
    }

    /** Une vente de 199,90 DH, acceptée par la banque. */
    protected JsonNode acceptedSale() throws Exception {
        switchAsksForOtp();
        switchAnswers(AUTHORIZATIONS, accepted());
        return confirm(pay(createOrder(1)));
    }

    protected void deletePayments() {
        jdbc.update("delete from refunds");
        jdbc.update("delete from payments");
    }

    /** Vieillit un paiement, pour ne pas attendre vraiment 10 minutes dans un test. */
    protected void timePasses(JsonNode payment, int seconds) {
        jdbc.update("""
                update payments set next_check_at = dateadd(second, ?, next_check_at),
                                    authorization_requested_at = dateadd(second, ?, authorization_requested_at)
                where transaction_id = ?""",
                -seconds, -seconds, UUID.fromString(payment.get("transactionId").asText()));
    }

    protected JsonNode find(JsonNode payment) throws Exception {
        return read(mvc.perform(get("/api/shop/payments/{id}", payment.get("transactionId").asText()))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsByteArray());
    }

    protected String firstProductId() throws Exception {
        return read(mvc.perform(get("/api/shop/products")).andExpect(status().isOk()).andReturn()
                .getResponse().getContentAsByteArray()).get(0).get("id").asText();
    }

    /** Le premier produit par ordre alphabétique est le coussin, à 199,90 DH. */
    protected String createOrder(int quantity) throws Exception {
        JsonNode order = read(mvc.perform(post("/api/shop/orders").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"lines\":[{\"productId\":\"" + firstProductId() + "\",\"quantity\":" + quantity + "}]}"))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsByteArray());
        assertThat(order.get("total").asLong()).isEqualTo(19990L * quantity);
        return order.get("id").asText();
    }

    protected JsonNode pay(String orderId) throws Exception {
        return read(mvc.perform(post("/api/shop/orders/{id}/payments", orderId)
                        .contentType(MediaType.APPLICATION_JSON).content(CARD))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsByteArray());
    }

    protected JsonNode confirm(JsonNode payment) throws Exception {
        return read(mvc.perform(post("/api/shop/payments/{id}/confirm", payment.get("transactionId").asText()))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsByteArray());
    }

    protected JsonNode read(byte[] json) throws Exception {
        return objectMapper.readTree(json);
    }
}
