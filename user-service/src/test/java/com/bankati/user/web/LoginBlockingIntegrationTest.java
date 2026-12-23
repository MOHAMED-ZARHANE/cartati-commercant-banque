package com.bankati.user.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.Collections;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import com.bankati.user.domain.Role;
import com.bankati.user.domain.User;
import com.bankati.user.repository.UserRepository;

/**
 * Vérifie que le compteur est vraiment enregistré en base malgré l'exception.
 * Un test avec Mockito ne le verrait pas, car il n'y a pas de transaction.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class LoginBlockingIntegrationTest {

    private static final String PASSWORD = "Client-Test-2026";

    @Autowired
    private MockMvc mvc;
    @Autowired
    private UserRepository userRepository;
    @Autowired
    private PasswordEncoder passwordEncoder;

    @Test
    void account_is_blocked_after_five_wrong_passwords() throws Exception {
        String phone = createClient("0655501001", "BL000001");

        for (int i = 0; i < 5; i++) {
            login(phone, "mauvais").andExpect(status().isUnauthorized());
        }

        assertThat(find(phone).isBlocked()).isTrue();
        login(phone, PASSWORD)
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("ACCOUNT_BLOCKED"));
    }

    @Test
    void account_stays_active_after_four_wrong_passwords() throws Exception {
        String phone = createClient("0655501002", "BL000002");

        for (int i = 0; i < 4; i++) {
            login(phone, "mauvais").andExpect(status().isUnauthorized());
        }
        assertThat(find(phone).getFailedLoginAttempts()).isEqualTo(4);

        login(phone, PASSWORD).andExpect(status().isOk());
        assertThat(find(phone).getFailedLoginAttempts()).isZero();
    }

    @Test
    void failures_at_the_same_time_are_all_counted() throws Exception {
        String phone = createClient("0655501003", "BL000003");

        List<Callable<Integer>> attempts = Collections.nCopies(5,
                () -> login(phone, "mauvais").andReturn().getResponse().getStatus());
        ExecutorService threads = Executors.newFixedThreadPool(5);
        try {
            for (Future<Integer> answer : threads.invokeAll(attempts)) {
                assertThat(answer.get()).isEqualTo(401);
            }
        } finally {
            threads.shutdown();
        }

        assertThat(find(phone).isBlocked()).isTrue();
    }

    private String createClient(String phone, String nationalId) {
        userRepository.save(User.create(phone, "Test", "Client", null, nationalId, Role.CLIENT,
                passwordEncoder.encode(PASSWORD), null));
        return phone;
    }

    private User find(String phone) {
        return userRepository.findByPhoneNumber(phone).orElseThrow();
    }

    private ResultActions login(String phone, String password) throws Exception {
        return mvc.perform(post("/api/auth/login")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"phoneNumber": "%s", "password": "%s"}
                        """.formatted(phone, password)));
    }
}
