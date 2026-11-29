package com.financetracker.core.dto;

import com.financetracker.core.model.Category;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public record CreateCategoryRequest(
    @NotBlank
    @Size(max = 255)
    String name,
    @NotNull
    Category.CategoryType type
) {}
