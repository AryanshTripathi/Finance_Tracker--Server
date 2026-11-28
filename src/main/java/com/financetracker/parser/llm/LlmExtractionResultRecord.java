package com.financetracker.parser.llm;

import com.financetracker.core.model.Transaction;

import java.math.BigDecimal;

public record LlmExtractionResultRecord(
        BigDecimal amount,
        String currency,
        String merchant,
        String transactionDateRaw,
        String dateFormatPattern,
        Transaction.TransactionType type,
        String externalRefId
) { }
