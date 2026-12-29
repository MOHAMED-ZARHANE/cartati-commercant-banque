package com.bankati.acquirer.dto;

import java.util.UUID;

/** price est en centimes. */
public record ProductResponse(UUID id, String name, String description, long price) {
}
