package com.bankati.acquirer.exception;

import org.springframework.http.HttpStatus;

public class InvalidTransitionException extends BusinessException {

    public InvalidTransitionException(String message) {
        super("INVALID_TRANSITION", HttpStatus.CONFLICT, message);
    }
}
