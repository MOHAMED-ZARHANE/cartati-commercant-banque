package com.bankati.acquirer.dto;

import java.util.List;
import java.util.UUID;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/** Pas de prix ici : le client pourrait le changer avant l'envoi. */
public record CreateOrderRequest(@NotEmpty @Size(max = 20) List<@NotNull @Valid Line> lines) {

    public record Line(@NotNull UUID productId, @NotNull @Min(1) @Max(20) Integer quantity) {
    }
}
