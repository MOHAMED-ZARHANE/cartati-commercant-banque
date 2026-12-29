package com.bankati.acquirer.repository;

import java.util.List;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

import com.bankati.acquirer.domain.Product;

public interface ProductRepository extends JpaRepository<Product, UUID> {

    List<Product> findAllByOrderByName();
}
