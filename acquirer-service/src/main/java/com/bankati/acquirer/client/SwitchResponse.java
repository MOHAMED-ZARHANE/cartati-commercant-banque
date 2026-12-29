package com.bankati.acquirer.client;

import java.util.UUID;

/** Ce que contient toujours une réponse du switch. Le transactionId est celui de la demande. */
interface SwitchResponse {

    UUID transactionId();

    Enum<?> status();
}
