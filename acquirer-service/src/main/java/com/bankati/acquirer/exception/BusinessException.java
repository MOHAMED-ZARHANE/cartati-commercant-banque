package com.bankati.acquirer.exception;

import org.springframework.http.HttpStatus;

/** Erreur métier attendue, avec un code stable et un statut HTTP (même principe que dans user-service). */
public abstract class BusinessException extends RuntimeException {

    private final String code;
    private final HttpStatus status;

    protected BusinessException(String code, HttpStatus status, String message) {
        super(message);
        this.code = code;
        this.status = status;
    }

    public String getCode() {
        return code;
    }

    public HttpStatus getStatus() {
        return status;
    }
}
