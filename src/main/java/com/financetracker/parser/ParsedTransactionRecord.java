package com.financetracker.parser;

import com.financetracker.core.model.Transaction;

import java.math.BigDecimal;
import java.time.Instant;

public record ParsedTransactionRecord(
        BigDecimal amount,
        String currency,
        String merchant,
        Instant transactionDate,
        Transaction.TransactionType type,
        String externalRefId
) {}
