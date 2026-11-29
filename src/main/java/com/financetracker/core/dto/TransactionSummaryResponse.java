package com.financetracker.core.dto;

import java.math.BigDecimal;

/**
 * Totals for a date range. Transfers are intentionally excluded: moving money between your
 * own accounts is neither spending nor income. uncategorizedCount is all-time, not range-bound.
 */
public record TransactionSummaryResponse(
    String currency,
    BigDecimal totalExpense,
    BigDecimal totalIncome,
    BigDecimal totalRefund,
    long uncategorizedCount
) {}
