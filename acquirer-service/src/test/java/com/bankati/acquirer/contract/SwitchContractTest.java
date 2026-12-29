package com.bankati.acquirer.contract;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.Test;

import com.atlassian.oai.validator.model.SimpleRequest;
import com.atlassian.oai.validator.model.SimpleResponse;
import com.bankati.acquirer.PaymentTestBase;
import com.github.tomakehurst.wiremock.stubbing.ServeEvent;

/**
 * Compare les messages que nous envoyons vraiment avec le contrat de l'équipe B (switch-api.yaml).
 * Les réponses du faux switch sont vérifiées aussi, sinon nos tests pourraient mentir.
 */
class SwitchContractTest extends PaymentTestBase {

    private static final Contract SWITCH_API = new Contract("switch-api.yaml");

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

    private static void checkMessages(int expected) {
        List<ServeEvent> messages = SWITCH.getAllServeEvents();
        assertThat(messages).hasSize(expected);
        for (ServeEvent message : messages) {
            SWITCH_API.check(
                    SimpleRequest.Builder.post(message.getRequest().getUrl())
                            .withContentType(message.getRequest().contentTypeHeader().firstValue())
                            .withHeader("X-Correlation-Id", message.getRequest().getHeader("X-Correlation-Id"))
                            .withBody(message.getRequest().getBodyAsString())
                            .build(),
                    SimpleResponse.Builder.status(message.getResponse().getStatus())
                            .withContentType("application/json")
                            .withBody(message.getResponse().getBodyAsString())
                            .build());
        }
    }
}
