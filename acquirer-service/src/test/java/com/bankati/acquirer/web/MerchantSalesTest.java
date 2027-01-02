package com.bankati.acquirer.web;

import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.matchingJsonPath;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;

import com.bankati.acquirer.service.PendingPaymentChecker;
import com.fasterxml.jackson.databind.JsonNode;
import com.github.tomakehurst.wiremock.client.WireMock;

/** CFL-65 : le commerçant voit ses ventes, les encaisse ou les annule. */
class MerchantSalesTest extends MerchantTestBase {

    private static final int ONE_DAY = 24 * 3600;

    @Autowired
    private PendingPaymentChecker checker;

    @Test
    void sales_are_listed_with_the_newest_first() throws Exception {
        JsonNode first = acceptedSale();
        switchAnswers(AUTHORIZATIONS, refused("SOLDE_INSUFFISANT"));
        JsonNode second = confirm(pay(createOrder(2)));

        JsonNode page = read(asOwner("GET", SALES).andExpect(status().isOk()));

        assertThat(page.get("totalElements").asInt()).isEqualTo(2);
        JsonNode newest = page.get("content").get(0);
        assertThat(newest.get("transactionId")).isEqualTo(second.get("transactionId"));
        assertThat(newest.get("status").asText()).isEqualTo("REFUSEE");
        assertThat(newest.get("refusalCode").asText()).isEqualTo("SOLDE_INSUFFISANT");
        assertThat(newest.get("amount").asLong()).isEqualTo(39980);
        assertThat(newest.get("maskedPan").asText()).isEqualTo("999901******0011");
        assertThat(page.get("content").get(1).get("transactionId")).isEqualTo(first.get("transactionId"));
    }

    @Test
    void sales_come_page_by_page() throws Exception {
        acceptedSale();
        acceptedSale();
        acceptedSale();

        JsonNode page = read(asOwner("GET", SALES + "?page=1&size=2").andExpect(status().isOk()));
        assertThat(page.get("content")).hasSize(1);
        assertThat(page.get("totalElements").asInt()).isEqualTo(3);

        for (String wrong : new String[]{"size=101", "size=0", "page=-1", "page=abc"}) {
            asOwner("GET", SALES + "?" + wrong).andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
        }
    }

    @Test
    void the_sale_of_another_merchant_does_not_exist() throws Exception {
        JsonNode sale = acceptedSale();
        UUID otherMerchant = UUID.randomUUID();
        jdbc.update("insert into merchants (id, name) values (?, 'Autre boutique')", otherMerchant);
        jdbc.update("update payments set merchant_id = ?", otherMerchant);

        assertThat(read(asOwner("GET", SALES)).get("content")).isEmpty();
        asOwner("POST", path(sale, "capture")).andExpect(status().isNotFound());
        asOwner("POST", path(sale, "cancel")).andExpect(status().isNotFound());
        SWITCH.verify(0, postRequestedFor(urlEqualTo(CAPTURES)));
        SWITCH.verify(0, postRequestedFor(urlEqualTo(CANCELLATIONS)));
    }

    @Test
    void a_sale_is_captured_once_even_with_two_clicks() throws Exception {
        JsonNode sale = acceptedSale();
        switchAnswers(CAPTURES, captured());

        JsonNode captured = read(asOwner("POST", path(sale, "capture")).andExpect(status().isOk()));
        assertThat(captured.get("status").asText()).isEqualTo("CAPTUREE");
        assertThat(captured.get("clearingDate").asText()).isEqualTo("2027-01-02");
        assertThat(captured.has("pendingAction")).isFalse();
        asOwner("POST", path(sale, "capture")).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CAPTUREE"));

        SWITCH.verify(1, postRequestedFor(urlEqualTo(CAPTURES))
                .withRequestBody(matchingJsonPath("$.transactionId", equalTo(sale.get("transactionId").asText())))
                .withRequestBody(matchingJsonPath("$.amount", equalTo("19990"))));
    }

    @Test
    void a_sale_is_cancelled_before_the_capture() throws Exception {
        JsonNode sale = acceptedSale();
        switchAnswers(CANCELLATIONS, cancelled());

        asOwner("POST", path(sale, "cancel")).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("ANNULEE"));
        asOwner("POST", path(sale, "cancel")).andExpect(status().isOk());

        SWITCH.verify(1, postRequestedFor(urlEqualTo(CANCELLATIONS))
                .withRequestBody(matchingJsonPath("$.reason", equalTo("COMMERCANT"))));
        asOwner("POST", path(sale, "capture")).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("INVALID_TRANSITION"));
    }

    @Test
    void forbidden_changes_never_reach_the_switch() throws Exception {
        JsonNode captured = acceptedSale();
        switchAnswers(CAPTURES, captured());
        asOwner("POST", path(captured, "capture"));
        JsonNode pending = pay(createOrder(1));
        switchAnswers(AUTHORIZATIONS, refused("CARTE_BLOQUEE"));
        JsonNode refused = confirm(pay(createOrder(1)));
        SWITCH.resetRequests();

        asOwner("POST", path(captured, "cancel")).andExpect(status().isConflict());
        for (JsonNode sale : List.of(pending, refused)) {
            asOwner("POST", path(sale, "capture")).andExpect(status().isConflict());
            asOwner("POST", path(sale, "cancel")).andExpect(status().isConflict());
        }
        assertThat(SWITCH.getAllServeEvents()).isEmpty();
    }

    /** Le switch est en panne : la vente reste AUTORISEE, puis le contrôle renvoie exactement la même demande. */
    @Test
    void a_capture_without_an_answer_is_sent_again() throws Exception {
        JsonNode sale = acceptedSale();
        switchAnswers(CAPTURES, WireMock.serverError());

        JsonNode waiting = read(asOwner("POST", path(sale, "capture")).andExpect(status().isOk()));
        assertThat(waiting.get("status").asText()).isEqualTo("AUTORISEE");
        assertThat(waiting.get("pendingAction").asText()).isEqualTo("ENCAISSEMENT");
        asOwner("POST", path(sale, "cancel")).andExpect(status().isConflict());

        switchAnswers(CAPTURES, captured());
        timePasses(sale, 13);
        checker.checkAll();

        assertThat(find(sale).get("status").asText()).isEqualTo("CAPTUREE");
        assertThat(SWITCH.findAll(postRequestedFor(urlEqualTo(CAPTURES))))
                .extracting(request -> request.getBodyAsString()).hasSize(2).containsOnly(
                        SWITCH.findAll(postRequestedFor(urlEqualTo(CAPTURES))).get(0).getBodyAsString());
    }

    @Test
    void a_cancellation_not_confirmed_yet_is_sent_again() throws Exception {
        JsonNode sale = acceptedSale();
        switchAnswers(CANCELLATIONS, WireMock.okJson("{" + SAME_ID
                + ",\"status\":\"EN_ATTENTE\",\"transactionKnown\":true}"));

        asOwner("POST", path(sale, "cancel")).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("AUTORISEE"))
                .andExpect(jsonPath("$.pendingAction").value("ANNULATION"));
        asOwner("POST", path(sale, "capture")).andExpect(status().isConflict());

        switchAnswers(CANCELLATIONS, cancelled());
        timePasses(sale, 13);
        checker.checkAll();

        assertThat(find(sale).get("status").asText()).isEqualTo("ANNULEE");
    }

    @Test
    void an_accepted_sale_is_captured_automatically_in_the_evening() throws Exception {
        JsonNode sale = acceptedSale();
        switchAnswers(CAPTURES, captured());
        checker.checkAll();
        assertThat(find(sale).get("status").asText()).isEqualTo("AUTORISEE");

        timePasses(sale, ONE_DAY);
        checker.checkAll();
        checker.checkAll();

        assertThat(find(sale).get("status").asText()).isEqualTo("CAPTUREE");
        SWITCH.verify(1, postRequestedFor(urlEqualTo(CAPTURES)));
    }

    /** Encaisser et annuler au même instant : un seul des deux gagne, l'autre reçoit 409. */
    @Test
    void capture_and_cancel_at_the_same_time_have_one_winner() throws Exception {
        switchAnswers(CAPTURES, captured());
        switchAnswers(CANCELLATIONS, cancelled());
        for (int i = 0; i < 5; i++) {
            JsonNode sale = acceptedSale();
            SWITCH.resetRequests();

            assertThat(together(() -> statusOf(path(sale, "capture")), () -> statusOf(path(sale, "cancel"))))
                    .containsExactlyInAnyOrder(200, 409);

            assertThat(SWITCH.findAll(postRequestedFor(WireMock.urlMatching("/internal/.*")))).hasSize(1);
        }
    }

    /** La dernière protection : la base refuse, même si le code Java a un bug. */
    @Test
    void database_refuses_a_sale_captured_and_cancelled() throws Exception {
        acceptedSale();

        assertThatThrownBy(() -> jdbc.update("update payments set capture_requested_at = created_at, "
                + "cancellation_requested_at = created_at")).isInstanceOf(DataIntegrityViolationException.class);
    }

    private int statusOf(String path) throws Exception {
        return asOwner("POST", path).andReturn().getResponse().getStatus();
    }

    private static List<Integer> together(Callable<Integer> one, Callable<Integer> two) throws Exception {
        try (ExecutorService threads = Executors.newFixedThreadPool(2)) {
            List<Future<Integer>> answers = threads.invokeAll(List.of(one, two));
            return List.of(answers.get(0).get(), answers.get(1).get());
        }
    }
}
