package com.bankati.acquirer.dto;

import java.util.UUID;

public record MerchantResponse(UUID id, String name, UUID ownerUserId) {
}
