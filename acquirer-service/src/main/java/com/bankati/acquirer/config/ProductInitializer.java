package com.bankati.acquirer.config;

import java.math.BigDecimal;
import java.util.List;

import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

import com.bankati.acquirer.domain.Product;
import com.bankati.acquirer.repository.ProductRepository;

/** Remplit le catalogue au premier démarrage, pour la démonstration. */
@Component
public class ProductInitializer implements ApplicationRunner {

    private final ProductRepository products;

    public ProductInitializer(ProductRepository products) {
        this.products = products;
    }

    @Override
    public void run(ApplicationArguments args) {
        if (products.count() > 0) {
            return;
        }
        products.saveAll(List.of(
                new Product("Théière en laiton", "Fabriquée à Fès, 0,8 litre", new BigDecimal("349.00")),
                new Product("Verres à thé", "Lot de 6 verres", new BigDecimal("129.90")),
                new Product("Coussin berbère", "En laine, 45 x 45 cm", new BigDecimal("199.90")),
                new Product("Tajine en terre cuite", "Pour 4 personnes", new BigDecimal("249.50")),
                new Product("Huile d'argan", "Flacon de 100 ml", new BigDecimal("89.00"))));
    }
}
