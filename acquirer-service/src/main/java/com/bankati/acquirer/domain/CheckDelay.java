package com.bankati.acquirer.domain;

import java.time.Duration;
import java.time.Instant;

/** Quand redemander une réponse au switch : souvent au début, puis moins souvent s'il est sûrement en panne. */
final class CheckDelay {

    private static final Duration CHECK_EVERY = Duration.ofSeconds(5);
    private static final Duration SLOW_CHECK_AFTER = Duration.ofMinutes(2);
    private static final Duration SLOW_CHECK_EVERY = Duration.ofMinutes(1);

    /** Plus long que l'appel au switch (1 s + 8 s). Après, sa réponse est vraiment perdue. */
    static final Duration ANSWER_LOST_AFTER = Duration.ofSeconds(12);

    private CheckDelay() {
    }

    static Instant next(Instant waitingSince) {
        Instant now = Instant.now();
        boolean recent = now.isBefore(waitingSince.plus(SLOW_CHECK_AFTER));
        return now.plus(recent ? CHECK_EVERY : SLOW_CHECK_EVERY);
    }
}
