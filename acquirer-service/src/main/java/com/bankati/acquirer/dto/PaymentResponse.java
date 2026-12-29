package com.bankati.acquirer.dto;

import java.time.Instant;
import java.util.UUID;

import com.bankati.acquirer.domain.RefusalCode;
import com.bankati.acquirer.domain.TransactionStatus;

/** otpUrl est présent seulement si le client doit encore taper son code chez sa banque. */
public record PaymentResponse(UUID transactionId, UUID orderId, TransactionStatus status, RefusalCode refusalCode,
                              long amount, String maskedPan, String authorizationCode, String otpUrl,
                              Instant updatedAt) {
}
