package com.financetracker.core.repository;

import com.financetracker.core.model.Transaction;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface TransactionRepository extends JpaRepository<Transaction, UUID> {
    List<Transaction> findByUserIdAndCategorizationStatus(UUID userId, Transaction.CategorizationStatus categorizationStatus);
    boolean existsByExternalRefIdAndUserId(String externalRefId, UUID userId);
}
