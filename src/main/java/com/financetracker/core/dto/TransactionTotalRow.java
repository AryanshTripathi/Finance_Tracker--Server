package com.financetracker.core.dto;

import com.financetracker.core.model.Transaction;

import java.math.BigDecimal;

/** Projection row for the summary aggregate query: one row per (type, currency). */
public record TransactionTotalRow(
    Transaction.TransactionType type,
    String currency,
    BigDecimal total,
    Long count
) {}
