package com.financetracker.core.controller;

import com.financetracker.core.dto.CategoryResponse;
import com.financetracker.core.dto.CreateCategoryRequest;
import com.financetracker.core.dto.RenameCategoryRequest;
import com.financetracker.core.service.CategoryService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/categories")
public class CategoryController {
    private final CategoryService categoryService;

    CategoryController(CategoryService categoryService) {
        this.categoryService = categoryService;
    }

    @GetMapping
    List<CategoryResponse> list(@AuthenticationPrincipal UUID userId) {
        return categoryService.list(userId);
    }

    @PostMapping
    ResponseEntity<CategoryResponse> create(@AuthenticationPrincipal UUID userId,
                                            @Valid @RequestBody CreateCategoryRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(categoryService.create(userId, request));
    }

    @PatchMapping("/{id}")
    CategoryResponse rename(@AuthenticationPrincipal UUID userId,
                            @PathVariable UUID id,
                            @Valid @RequestBody RenameCategoryRequest request) {
        return categoryService.rename(userId, id, request.name());
    }

    @DeleteMapping("/{id}")
    ResponseEntity<Void> delete(@AuthenticationPrincipal UUID userId, @PathVariable UUID id) {
        categoryService.delete(userId, id);
        return ResponseEntity.noContent().build();
    }
}
