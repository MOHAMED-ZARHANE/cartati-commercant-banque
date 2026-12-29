package com.bankati.acquirer.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;

import org.junit.jupiter.api.Test;

class MoneyTest {

    @Test
    void dirhams_become_cents() {
        assertThat(Money.toCents(new BigDecimal("199.90"))).isEqualTo(19990);
        assertThat(Money.toCents(new BigDecimal("89"))).isEqualTo(8900);
    }

    @Test
    void a_third_decimal_is_an_error_not_a_rounding() {
        assertThatThrownBy(() -> Money.toCents(new BigDecimal("199.905"))).isInstanceOf(ArithmeticException.class);
    }
}
