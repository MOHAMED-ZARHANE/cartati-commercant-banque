package com.bankati.acquirer.exception;

import org.springframework.http.HttpStatus;

public class NotFoundException extends BusinessException {

    public NotFoundException(String what, Object id) {
        super("UNKNOWN_RESOURCE", HttpStatus.NOT_FOUND, what + " introuvable : " + id);
    }
}
