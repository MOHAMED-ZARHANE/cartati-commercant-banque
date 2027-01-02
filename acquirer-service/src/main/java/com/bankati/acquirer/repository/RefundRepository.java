package com.bankati.acquirer.repository;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

import com.bankati.acquirer.domain.Refund;
import com.bankati.acquirer.domain.RefundStatus;

public interface RefundRepository extends JpaRepository<Refund, UUID> {

    /** Les remboursements de plusieurs ventes en une seule requête, pour ne pas en faire une par ligne affichée. */
    List<Refund> findByTransactionIdInOrderByRequestedAt(Collection<UUID> transactionIds);

    List<Refund> findByStatusAndNextCheckAtLessThanEqualOrderByNextCheckAt(RefundStatus status, Instant now);
}
