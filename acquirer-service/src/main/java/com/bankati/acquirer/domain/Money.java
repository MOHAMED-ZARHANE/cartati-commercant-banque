package com.bankati.acquirer.domain;

import java.math.BigDecimal;

/** BigDecimal dans le code, centimes en nombre entier dans les messages. Jamais de double. */
public final class Money {

    /** Le dirham, seule devise du projet. */
    public static final String CURRENCY = "MAD";

    private Money() {
    }

    /** 199.90 donne 19990. Une erreur est lancée s'il y a plus de 2 décimales, on n'arrondit pas. */
    public static long toCents(BigDecimal amount) {
        return amount.movePointRight(2).longValueExact();
    }

    /** 19990 donne 199.90. */
    public static BigDecimal fromCents(long cents) {
        return BigDecimal.valueOf(cents, 2);
    }
}
