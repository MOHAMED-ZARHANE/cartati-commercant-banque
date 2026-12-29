package com.bankati.acquirer.dto;

import java.util.List;
import java.util.UUID;

/** Les montants sont en centimes. */
public record OrderResponse(UUID id, List<Line> lines, long total) {

    public record Line(String productName, long unitPrice, int quantity) {
    }
}
