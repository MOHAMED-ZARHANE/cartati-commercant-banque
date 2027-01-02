package com.bankati.acquirer.exception;

import org.springframework.http.HttpStatus;

/** Le même identifiant est réutilisé pour une autre demande. */
public class IdempotencyConflictException extends BusinessException {

    public IdempotencyConflictException(String message) {
        super("IDEMPOTENCY_CONFLICT", HttpStatus.CONFLICT, message);
    }
}
