package com.financetracker.core.dto;

import com.financetracker.core.model.Transaction;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.UUID;

/** Web view of a transaction. Deliberately omits userId and externalRefId. */
public record TransactionResponse(
    UUID id,
    BigDecimal amount,
    String currency,
    LocalDate transactionDate,
    OffsetDateTime transactionTimestamp,
    String counterParty,
    String description,
    Transaction.TransactionType type,
    Transaction.CategorizationStatus categorizationStatus,
    UUID categoryId,
    String source,
    Instant createdAt
) {}
