package com.financetracker.core.controller;

import com.financetracker.core.dto.PageResponse;
import com.financetracker.core.dto.TransactionResponse;
import com.financetracker.core.dto.TransactionSummaryResponse;
import com.financetracker.core.dto.UpdateTransactionCategoryRequest;
import com.financetracker.core.model.Transaction.CategorizationStatus;
import com.financetracker.core.model.Transaction.TransactionType;
import com.financetracker.core.service.TransactionService;
import jakarta.validation.Valid;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.util.UUID;

@RestController
@RequestMapping("/transactions")
public class TransactionController {
    private final TransactionService transactionService;

    TransactionController(TransactionService transactionService) {
        this.transactionService = transactionService;
    }

    /** Dates are inclusive calendar dates (yyyy-MM-dd) compared against transaction_date. */
    @GetMapping
    PageResponse<TransactionResponse> list(
            @AuthenticationPrincipal UUID userId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @RequestParam(required = false) TransactionType type,
            @RequestParam(required = false) CategorizationStatus status,
            @RequestParam(required = false) UUID categoryId,
            @RequestParam(defaultValue = "false") boolean uncategorized,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "25") int size
    ) {
        return transactionService.list(userId, new TransactionService.ListFilter(
                from, to, type, status, categoryId, uncategorized, page, size));
    }

    @GetMapping("/summary")
    TransactionSummaryResponse summary(
            @AuthenticationPrincipal UUID userId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to
    ) {
        return transactionService.summary(userId, from, to);
    }

    @GetMapping("/{id}")
    TransactionResponse get(@AuthenticationPrincipal UUID userId, @PathVariable UUID id) {
        return transactionService.get(userId, id);
    }

    @PatchMapping("/{id}")
    TransactionResponse setCategory(@AuthenticationPrincipal UUID userId,
                                    @PathVariable UUID id,
                                    @Valid @RequestBody UpdateTransactionCategoryRequest request) {
        return transactionService.setCategory(userId, id, request.categoryId());
    }
}
