package com.bankati.user.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.lenient;

import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.crypto.password.PasswordEncoder;

import com.bankati.user.domain.Role;
import com.bankati.user.domain.User;
import com.bankati.user.dto.LoginRequest;
import com.bankati.user.exception.AccountBlockedException;
import com.bankati.user.exception.InvalidCredentialsException;
import com.bankati.user.repository.UserRepository;

@ExtendWith(MockitoExtension.class)
class AuthServiceTest {

    private static final String PHONE = "0611223344";

    @Mock
    private UserRepository userRepository;
    @Mock
    private PasswordEncoder passwordEncoder;

    private AuthService authService;
    private User user;

    @BeforeEach
    void setUp() {
        authService = new AuthService(userRepository, passwordEncoder);
        user = User.create(PHONE, "Sara", "Alaoui", null, "AB123456", Role.CLIENT, "hash", UUID.randomUUID());
        lenient().when(userRepository.findWithLockByPhoneNumber(PHONE)).thenReturn(Optional.of(user));
        lenient().when(passwordEncoder.matches("bon", "hash")).thenReturn(true);
    }

    @Test
    void user_stays_active_after_four_failed_logins() {
        failToLogin(4);

        assertThat(user.isBlocked()).isFalse();
        assertThat(user.getFailedLoginAttempts()).isEqualTo(4);
    }

    @Test
    void user_is_blocked_after_five_failed_logins() {
        failToLogin(5);

        assertThat(user.isBlocked()).isTrue();
        assertThatThrownBy(() -> authService.login(new LoginRequest(PHONE, "bon")))
                .isInstanceOf(AccountBlockedException.class);
    }

    @Test
    void successful_login_resets_the_counter() {
        failToLogin(4);
        authService.login(new LoginRequest(PHONE, "bon"));
        assertThat(user.getFailedLoginAttempts()).isZero();

        failToLogin(4);
        assertThat(user.isBlocked()).isFalse();
    }

    private void failToLogin(int times) {
        for (int i = 0; i < times; i++) {
            assertThatThrownBy(() -> authService.login(new LoginRequest(PHONE, "faux")))
                    .isInstanceOf(InvalidCredentialsException.class);
        }
    }
}
