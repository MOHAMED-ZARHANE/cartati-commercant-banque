package com.bankati.acquirer.dto;

import java.util.List;

/** Une page de ventes, et le nombre total de ventes pour que l'écran calcule le nombre de pages. */
public record SalesPageResponse(List<SaleResponse> content, long totalElements) {
}
