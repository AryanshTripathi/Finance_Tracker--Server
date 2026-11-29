package com.financetracker.core.service;

import com.financetracker.core.dto.CategoryResponse;
import com.financetracker.core.dto.CreateCategoryRequest;
import com.financetracker.core.model.Category;
import com.financetracker.core.repository.CategoryRepository;
import com.financetracker.core.repository.TransactionRepository;
import com.financetracker.exception.CategoryAlreadyExistsException;
import com.financetracker.exception.CategoryModificationNotAllowedException;
import com.financetracker.exception.CategoryNotFoundException;
import com.financetracker.utils.ResponseConverter;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Comparator;
import java.util.List;
import java.util.UUID;

@Service
public class CategoryService {
    private static final Logger log = LoggerFactory.getLogger(CategoryService.class);

    private final CategoryRepository categoryRepository;
    private final TransactionRepository transactionRepository;

    CategoryService(CategoryRepository categoryRepository, TransactionRepository transactionRepository) {
        this.categoryRepository = categoryRepository;
        this.transactionRepository = transactionRepository;
    }

    /** Shared defaults plus the user's own, defaults first then alphabetical. */
    public List<CategoryResponse> list(UUID userId) {
        return categoryRepository.findByUserIdOrIsDefaultTrue(userId).stream()
                .sorted(Comparator.comparing((Category c) -> !c.isDefault())
                        .thenComparing(Category::getName, String.CASE_INSENSITIVE_ORDER))
                .map(ResponseConverter::toCategoryResponse)
                .toList();
    }

    public CategoryResponse create(UUID userId, CreateCategoryRequest request) {
        String name = request.name().trim();
        assertNameAvailable(userId, name, request.type(), null);
        Category saved = categoryRepository.save(new Category(name, request.type(), userId));
        log.info("Created category {} for user {}", saved.getId(), userId);
        return ResponseConverter.toCategoryResponse(saved);
    }

    public CategoryResponse rename(UUID userId, UUID categoryId, String newName) {
        Category category = findOwnedEditable(userId, categoryId);
        String name = newName.trim();
        if (!name.equals(category.getName())) {
            assertNameAvailable(userId, name, category.getType(), category.getId());
            category.setName(name);
            category = categoryRepository.save(category);
        }
        return ResponseConverter.toCategoryResponse(category);
    }

    @Transactional
    public void delete(UUID userId, UUID categoryId) {
        Category category = findOwnedEditable(userId, categoryId);
        int reset = transactionRepository.uncategorizeByCategory(userId, categoryId);
        categoryRepository.delete(category);
        log.info("Deleted category {} for user {}; {} transactions reset to UNCATEGORIZED", categoryId, userId, reset);
    }

    /**
     * Visible to this user = a shared default or one they own. Anything else is reported as
     * not found so ids belonging to other users can't be probed.
     */
    public Category findVisible(UUID userId, UUID categoryId) {
        return categoryRepository.findById(categoryId)
                .filter(c -> c.isDefault() || userId.equals(c.getUserId()))
                .orElseThrow(() -> new CategoryNotFoundException(categoryId));
    }

    private Category findOwnedEditable(UUID userId, UUID categoryId) {
        Category category = findVisible(userId, categoryId);
        if (category.isDefault()) {
            throw new CategoryModificationNotAllowedException("Default categories cannot be renamed or deleted");
        }
        return category;
    }

    /**
     * The DB constraint is unique per (owner, name, type) and is case-sensitive, and it can't see
     * defaults (owner is NULL there). Check here so "food" can't shadow the default "Food".
     */
    private void assertNameAvailable(UUID userId, String name, Category.CategoryType type, UUID excludeId) {
        boolean taken = categoryRepository.findByUserIdOrIsDefaultTrue(userId).stream()
                .filter(c -> !c.getId().equals(excludeId))
                .anyMatch(c -> c.getType() == type && c.getName().equalsIgnoreCase(name));
        if (taken) {
            throw new CategoryAlreadyExistsException(
                    "A " + type.name().toLowerCase() + " category named \"" + name + "\" already exists");
        }
    }
}
