package com.financetracker.core.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record RenameCategoryRequest(
    @NotBlank
    @Size(max = 255)
    String name
) {}
