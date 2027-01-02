package com.bankati.acquirer.repository;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;

import com.bankati.acquirer.domain.Payment;
import com.bankati.acquirer.domain.TransactionStatus;

import jakarta.persistence.LockModeType;

public interface PaymentRepository extends JpaRepository<Payment, UUID> {

    /** Verrouille la ligne : deux demandes en même temps sur le même paiement passent l'une après l'autre. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<Payment> findWithLockByTransactionId(UUID transactionId);

    Optional<Payment> findFirstByOrderIdAndStatusNotInOrderByCreatedAtDesc(UUID orderId,
                                                                           Collection<TransactionStatus> excluded);

    List<Payment> findByStatusInAndNextCheckAtLessThanEqualOrderByNextCheckAt(Collection<TransactionStatus> statuses,
                                                                              Instant now);

    Page<Payment> findByMerchantIdOrderByCreatedAtDescTransactionId(UUID merchantId, Pageable page);
}
