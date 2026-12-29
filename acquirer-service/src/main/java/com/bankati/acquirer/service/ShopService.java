package com.bankati.acquirer.service;

import java.util.List;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.bankati.acquirer.domain.Money;
import com.bankati.acquirer.domain.OrderLine;
import com.bankati.acquirer.domain.Product;
import com.bankati.acquirer.domain.PurchaseOrder;
import com.bankati.acquirer.dto.CreateOrderRequest;
import com.bankati.acquirer.dto.OrderResponse;
import com.bankati.acquirer.dto.ProductResponse;
import com.bankati.acquirer.exception.NotFoundException;
import com.bankati.acquirer.repository.ProductRepository;
import com.bankati.acquirer.repository.PurchaseOrderRepository;

/** Le catalogue et les commandes. */
@Service
@Transactional(readOnly = true)
public class ShopService {

    private static final Logger log = LoggerFactory.getLogger(ShopService.class);

    private final ProductRepository products;
    private final PurchaseOrderRepository orders;

    public ShopService(ProductRepository products, PurchaseOrderRepository orders) {
        this.products = products;
        this.orders = orders;
    }

    public List<ProductResponse> findProducts() {
        return products.findAllByOrderByName().stream()
                .map(p -> new ProductResponse(p.getId(), p.getName(), p.getDescription(), Money.toCents(p.getPrice())))
                .toList();
    }

    @Transactional
    public OrderResponse createOrder(CreateOrderRequest request) {
        List<OrderLine> lines = request.lines().stream()
                .map(line -> new OrderLine(getProduct(line.productId()), line.quantity()))
                .toList();
        PurchaseOrder order = orders.save(new PurchaseOrder(lines));
        log.info("Commande créée id={} total={}", order.getId(), order.getTotal());
        return toResponse(order);
    }

    public OrderResponse findOrder(UUID orderId) {
        return toResponse(orders.findById(orderId).orElseThrow(() -> new NotFoundException("Commande", orderId)));
    }

    private Product getProduct(UUID id) {
        return products.findById(id).orElseThrow(() -> new NotFoundException("Produit", id));
    }

    private static OrderResponse toResponse(PurchaseOrder order) {
        List<OrderResponse.Line> lines = order.getLines().stream()
                .map(l -> new OrderResponse.Line(l.getProductName(), Money.toCents(l.getUnitPrice()), l.getQuantity()))
                .toList();
        return new OrderResponse(order.getId(), lines, Money.toCents(order.getTotal()));
    }
}
