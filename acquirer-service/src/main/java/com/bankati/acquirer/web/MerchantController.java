package com.bankati.acquirer.web;

import java.util.UUID;

import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.bankati.acquirer.config.OpenApiConfig;
import com.bankati.acquirer.dto.AssignOwnerRequest;
import com.bankati.acquirer.dto.MerchantResponse;
import com.bankati.acquirer.dto.RefundInput;
import com.bankati.acquirer.dto.SaleResponse;
import com.bankati.acquirer.dto.SalesPageResponse;
import com.bankati.acquirer.service.MerchantService;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;

/** L'espace commerçant. Les rôles sont vérifiés dans SecurityConfig. Voir contracts/acquirer-api.yaml. */
@RestController
@RequestMapping("/api/merchants")
@Tag(name = "Commerçant")
@SecurityRequirement(name = OpenApiConfig.TOKEN)
public class MerchantController {

    private final MerchantService merchantService;

    public MerchantController(MerchantService merchantService) {
        this.merchantService = merchantService;
    }

    @GetMapping("/me/payments")
    @Operation(summary = "Lister mes ventes")
    public SalesPageResponse sales(@AuthenticationPrincipal Jwt token,
                                   @RequestParam(defaultValue = "0") @Min(0) int page,
                                   @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        return merchantService.findSales(userId(token), page, size);
    }

    @PostMapping("/me/payments/{transactionId}/capture")
    @Operation(summary = "Encaisser une vente")
    public SaleResponse capture(@AuthenticationPrincipal Jwt token, @PathVariable UUID transactionId) {
        return merchantService.capture(userId(token), transactionId);
    }

    @PostMapping("/me/payments/{transactionId}/cancel")
    @Operation(summary = "Annuler une vente")
    public SaleResponse cancel(@AuthenticationPrincipal Jwt token, @PathVariable UUID transactionId) {
        return merchantService.cancel(userId(token), transactionId);
    }

    @PostMapping("/me/payments/{transactionId}/refunds")
    @Operation(summary = "Rembourser tout ou une partie d'une vente encaissée")
    public SaleResponse refund(@AuthenticationPrincipal Jwt token, @PathVariable UUID transactionId,
                               @Valid @RequestBody RefundInput refund) {
        return merchantService.refund(userId(token), transactionId, refund);
    }

    @PutMapping("/{merchantId}/owner")
    @Operation(summary = "Donner un commerce à un compte commerçant (ADMIN)")
    public MerchantResponse assignOwner(@PathVariable UUID merchantId,
                                        @Valid @RequestBody AssignOwnerRequest request) {
        return merchantService.assignOwner(merchantId, request.userId());
    }

    private static UUID userId(Jwt token) {
        return UUID.fromString(token.getSubject());
    }
}
