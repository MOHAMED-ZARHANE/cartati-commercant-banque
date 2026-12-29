package com.bankati.acquirer.repository;

import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

import com.bankati.acquirer.domain.PurchaseOrder;

public interface PurchaseOrderRepository extends JpaRepository<PurchaseOrder, UUID> {
}
