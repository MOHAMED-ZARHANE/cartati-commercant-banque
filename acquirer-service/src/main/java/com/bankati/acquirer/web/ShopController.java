package com.bankati.acquirer.web;

import java.net.URI;
import java.util.List;
import java.util.UUID;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.bankati.acquirer.dto.CardRequest;
import com.bankati.acquirer.dto.CreateOrderRequest;
import com.bankati.acquirer.dto.OrderResponse;
import com.bankati.acquirer.dto.PaymentResponse;
import com.bankati.acquirer.dto.ProductResponse;
import com.bankati.acquirer.service.PaymentService;
import com.bankati.acquirer.service.ShopService;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;

/** La boutique, sans connexion. Voir contracts/acquirer-api.yaml. */
@RestController
@RequestMapping("/api/shop")
@Tag(name = "Boutique")
public class ShopController {

    private final ShopService shopService;
    private final PaymentService paymentService;

    public ShopController(ShopService shopService, PaymentService paymentService) {
        this.shopService = shopService;
        this.paymentService = paymentService;
    }

    @GetMapping("/products")
    @Operation(summary = "Lister les produits")
    public List<ProductResponse> products() {
        return shopService.findProducts();
    }

    @PostMapping("/orders")
    @Operation(summary = "Créer une commande")
    public ResponseEntity<OrderResponse> createOrder(@Valid @RequestBody CreateOrderRequest request) {
        OrderResponse order = shopService.createOrder(request);
        return ResponseEntity.created(URI.create("/api/shop/orders/" + order.id())).body(order);
    }

    @GetMapping("/orders/{orderId}")
    @Operation(summary = "Lire une commande")
    public OrderResponse order(@PathVariable UUID orderId) {
        return shopService.findOrder(orderId);
    }

    @PostMapping("/orders/{orderId}/payments")
    @Operation(summary = "Payer une commande par carte")
    public PaymentResponse pay(@PathVariable UUID orderId, @Valid @RequestBody CardRequest card) {
        return paymentService.pay(orderId, card);
    }

    @PostMapping("/payments/{transactionId}/confirm")
    @Operation(summary = "Continuer après le code OTP")
    public PaymentResponse confirm(@PathVariable UUID transactionId) {
        return paymentService.confirm(transactionId);
    }

    @GetMapping("/payments/{transactionId}")
    @Operation(summary = "Lire le statut d'un paiement")
    public PaymentResponse payment(@PathVariable UUID transactionId) {
        return paymentService.find(transactionId);
    }
}
