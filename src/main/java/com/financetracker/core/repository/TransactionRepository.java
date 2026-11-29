package com.financetracker.core.repository;

import com.financetracker.core.dto.TransactionTotalRow;
import com.financetracker.core.model.Transaction;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface TransactionRepository extends JpaRepository<Transaction, UUID>, JpaSpecificationExecutor<Transaction> {
    List<Transaction> findByUserIdAndCategorizationStatus(UUID userId, Transaction.CategorizationStatus categorizationStatus);
    boolean existsByExternalRefIdAndUserId(String externalRefId, UUID userId);

    /** Ownership-scoped lookup: another user's id behaves exactly like a missing one. */
    Optional<Transaction> findByIdAndUserId(UUID id, UUID userId);

    long countByUserIdAndCategoryIdIsNull(UUID userId);

    @Query("""
            select new com.financetracker.core.dto.TransactionTotalRow(t.type, t.currency, sum(t.amount), count(t))
            from Transaction t
            where t.userId = :userId and t.transactionDate between :from and :to
            group by t.type, t.currency
            """)
    List<TransactionTotalRow> sumByTypeAndCurrency(@Param("userId") UUID userId,
                                                   @Param("from") LocalDate from,
                                                   @Param("to") LocalDate to);

    /** Used when a custom category is deleted: the FK only nulls category_id, it doesn't fix the status. */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            update Transaction t
            set t.categoryId = null,
                t.categorizationStatus = com.financetracker.core.model.Transaction.CategorizationStatus.UNCATEGORIZED,
                t.updatedAt = instant
            where t.userId = :userId and t.categoryId = :categoryId
            """)
    int uncategorizeByCategory(@Param("userId") UUID userId, @Param("categoryId") UUID categoryId);
}
