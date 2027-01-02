package com.bankati.acquirer.exception;

import org.springframework.http.HttpStatus;

public class RefundLimitException extends BusinessException {

    public RefundLimitException() {
        super("REFUND_LIMIT_EXCEEDED", HttpStatus.UNPROCESSABLE_ENTITY,
                "Le montant dépasse ce qui reste à rembourser");
    }
}
