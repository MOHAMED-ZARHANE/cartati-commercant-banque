package com.bankati.acquirer.dto;

import java.util.UUID;

import jakarta.validation.constraints.NotNull;

public record AssignOwnerRequest(@NotNull(message = "Le compte est obligatoire") UUID userId) {
}
