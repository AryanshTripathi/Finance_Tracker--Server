package com.financetracker.core.dto;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.financetracker.core.model.Category;

import java.util.UUID;

public record CategoryResponse(
    UUID id,
    String name,
    Category.CategoryType type,
    // Pinned: the entity's Lombok getter isDefault() serializes as "default"; keep the wire name stable
    // even if this record is ever turned into a class.
    @JsonProperty("isDefault")
    boolean isDefault
) {}
