package com.financetracker.core.dto;

import jakarta.validation.constraints.NotNull;

import java.util.UUID;

public record UpdateTransactionCategoryRequest(
    @NotNull
    UUID categoryId
) {}
