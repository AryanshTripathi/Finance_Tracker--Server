package com.financetracker.core.dto;

import org.springframework.data.domain.Page;

import java.util.List;
import java.util.function.Function;

/**
 * Stable paging envelope. Serializing Spring's Page directly is discouraged
 * (its JSON shape is an implementation detail and logs a warning).
 */
public record PageResponse<T>(
    List<T> items,
    int page,
    int size,
    long totalItems,
    int totalPages
) {
    public static <E, T> PageResponse<T> from(Page<E> page, Function<E, T> mapper) {
        return new PageResponse<>(
            page.getContent().stream().map(mapper).toList(),
            page.getNumber(),
            page.getSize(),
            page.getTotalElements(),
            // Always report at least one page so "Page 1 of 1" holds for an empty result.
            Math.max(1, page.getTotalPages())
        );
    }
}
