package com.bankati.acquirer.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.MediaType;

import com.bankati.acquirer.TestTokens;

/** Qui peut entrer dans l'espace commerçant. Les jetons sont vraiment signés, rien n'est simulé côté Spring. */
class MerchantSecurityTest extends MerchantTestBase {

    private static final String OWNER_PATH = "/api/merchants/" + MERCHANT_ID + "/owner";

    @Test
    void the_shop_needs_no_token_but_the_sales_do() throws Exception {
        mvc.perform(get("/api/shop/products")).andExpect(status().isOk());

        mvc.perform(get(SALES)).andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));
    }

    @Test
    void bad_tokens_are_refused() throws Exception {
        String wrongUse = TestTokens.forAudience("cartati-password-change", OWNER);
        for (String token : new String[]{TestTokens.expired(OWNER), TestTokens.forged(OWNER), wrongUse, "abc"}) {
            call("GET", SALES, token).andExpect(status().isUnauthorized())
                    .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));
        }
    }

    /** Même avec l'identifiant du propriétaire : c'est le rôle écrit dans le jeton qui compte. */
    @ParameterizedTest
    @ValueSource(strings = {"CLIENT", "AGENT", "ADMIN", "ENSEIGNANT"})
    void other_roles_are_refused(String role) throws Exception {
        call("GET", SALES, TestTokens.of(role, OWNER)).andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN_OPERATION"));
    }

    @Test
    void a_merchant_without_a_shop_sees_nothing() throws Exception {
        call("GET", SALES, TestTokens.of("COMMERCANT", UUID.randomUUID())).andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN_OPERATION"));
    }

    @Test
    void only_an_admin_chooses_the_owner() throws Exception {
        UUID newOwner = UUID.randomUUID();
        for (String role : new String[]{"COMMERCANT", "CLIENT", "AGENT"}) {
            assignOwner(role, newOwner, 403);
        }
        assertThat(currentOwner()).isEqualTo(OWNER);

        assignOwner("ADMIN", newOwner, 200);
        assertThat(currentOwner()).isEqualTo(newOwner);
        call("GET", SALES, TestTokens.of("COMMERCANT", newOwner)).andExpect(status().isOk());
        asOwner("GET", SALES).andExpect(status().isForbidden());
    }

    @Test
    void a_route_that_is_not_listed_is_closed() throws Exception {
        call("GET", "/api/merchants", TestTokens.of("ADMIN", OWNER)).andExpect(status().isForbidden());
        mvc.perform(get("/internal/test")).andExpect(status().isUnauthorized());
    }

    private void assignOwner(String role, UUID newOwner, int expectedStatus) throws Exception {
        mvc.perform(put(OWNER_PATH).header("Authorization", "Bearer " + TestTokens.of(role, UUID.randomUUID()))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"userId\":\"" + newOwner + "\"}"))
                .andExpect(status().is(expectedStatus));
    }

    private UUID currentOwner() {
        return jdbc.queryForObject("select owner_user_id from merchants where id = ?", UUID.class, MERCHANT_ID);
    }
}
