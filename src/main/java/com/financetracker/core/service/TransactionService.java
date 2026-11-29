package com.financetracker.core.service;

import com.financetracker.core.dto.PageResponse;
import com.financetracker.core.dto.TransactionResponse;
import com.financetracker.core.dto.TransactionSummaryResponse;
import com.financetracker.core.dto.TransactionTotalRow;
import com.financetracker.core.model.Category;
import com.financetracker.core.model.Transaction;
import com.financetracker.core.model.Transaction.CategorizationStatus;
import com.financetracker.core.model.Transaction.TransactionType;
import com.financetracker.core.repository.TransactionRepository;
import com.financetracker.exception.InvalidRequestException;
import com.financetracker.exception.TransactionNotFoundException;
import com.financetracker.utils.ResponseConverter;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

@Service
public class TransactionService {
    private static final Logger log = LoggerFactory.getLogger(TransactionService.class);

    public static final int MAX_PAGE_SIZE = 100;
    private static final String DEFAULT_CURRENCY = "INR";
    // Open-ended ranges become these bounds so the summary query never binds a null date.
    private static final LocalDate MIN_DATE = LocalDate.of(1900, 1, 1);
    private static final LocalDate MAX_DATE = LocalDate.of(9999, 12, 31);

    private static final Sort NEWEST_FIRST = Sort.by(
            Sort.Order.desc("transactionDate"),
            Sort.Order.desc("transactionTimestamp"),
            Sort.Order.desc("createdAt"));

    private final TransactionRepository transactionRepository;
    private final CategoryService categoryService;

    TransactionService(TransactionRepository transactionRepository, CategoryService categoryService) {
        this.transactionRepository = transactionRepository;
        this.categoryService = categoryService;
    }

    public record ListFilter(
            LocalDate from,
            LocalDate to,
            TransactionType type,
            CategorizationStatus status,
            UUID categoryId,
            boolean uncategorized,
            int page,
            int size
    ) {}

    public PageResponse<TransactionResponse> list(UUID userId, ListFilter f) {
        validateRange(f.from(), f.to());
        if (f.uncategorized() && f.categoryId() != null) {
            throw new InvalidRequestException("Use either categoryId or uncategorized, not both");
        }
        if (f.page() < 0) {
            throw new InvalidRequestException("page must be >= 0");
        }
        int size = Math.clamp(f.size(), 1, MAX_PAGE_SIZE);

        // userId always comes from the JWT, never from the request: this is the isolation boundary.
        Specification<Transaction> spec = (root, q, cb) -> cb.equal(root.get("userId"), userId);
        if (f.from() != null) spec = spec.and((root, q, cb) -> cb.greaterThanOrEqualTo(root.get("transactionDate"), f.from()));
        if (f.to() != null) spec = spec.and((root, q, cb) -> cb.lessThanOrEqualTo(root.get("transactionDate"), f.to()));
        if (f.type() != null) spec = spec.and((root, q, cb) -> cb.equal(root.get("type"), f.type()));
        if (f.status() != null) spec = spec.and((root, q, cb) -> cb.equal(root.get("categorizationStatus"), f.status()));
        if (f.categoryId() != null) spec = spec.and((root, q, cb) -> cb.equal(root.get("categoryId"), f.categoryId()));
        if (f.uncategorized()) spec = spec.and((root, q, cb) -> cb.isNull(root.get("categoryId")));

        var page = transactionRepository.findAll(spec, PageRequest.of(f.page(), size, NEWEST_FIRST));
        return PageResponse.from(page, ResponseConverter::toTransactionResponse);
    }

    public TransactionSummaryResponse summary(UUID userId, LocalDate from, LocalDate to) {
        validateRange(from, to);
        List<TransactionTotalRow> rows = transactionRepository.sumByTypeAndCurrency(
                userId, from != null ? from : MIN_DATE, to != null ? to : MAX_DATE);

        // Totals across currencies can't be added, so report the user's dominant currency only.
        String currency = rows.stream()
                .collect(Collectors.groupingBy(TransactionTotalRow::currency, Collectors.summingLong(TransactionTotalRow::count)))
                .entrySet().stream()
                .max(Map.Entry.comparingByValue())
                .map(Map.Entry::getKey)
                .orElse(DEFAULT_CURRENCY);

        Map<TransactionType, BigDecimal> totals = rows.stream()
                .filter(r -> r.currency().equals(currency))
                .collect(Collectors.toMap(TransactionTotalRow::type, TransactionTotalRow::total, BigDecimal::add));

        return new TransactionSummaryResponse(
                currency,
                totals.getOrDefault(TransactionType.EXPENSE, BigDecimal.ZERO),
                totals.getOrDefault(TransactionType.INCOME, BigDecimal.ZERO),
                totals.getOrDefault(TransactionType.REFUND, BigDecimal.ZERO),
                transactionRepository.countByUserIdAndCategoryIdIsNull(userId));
    }

    public TransactionResponse get(UUID userId, UUID transactionId) {
        return ResponseConverter.toTransactionResponse(findOwned(userId, transactionId));
    }

    /**
     * Web re-categorization. Unlike the Telegram flow, this is allowed even when a category is
     * already set — the web app is the escape hatch for fixing a wrong category.
     */
    public TransactionResponse setCategory(UUID userId, UUID transactionId, UUID categoryId) {
        Transaction transaction = findOwned(userId, transactionId);
        Category category = categoryService.findVisible(userId, categoryId);

        if (!isCompatible(transaction.getType(), category.getType())) {
            throw new InvalidRequestException(
                    "A " + category.getType().name().toLowerCase() + " category can't be applied to a "
                            + transaction.getType().name().toLowerCase() + " transaction");
        }

        transaction.setCategoryId(category.getId());
        transaction.setCategorizationStatus(CategorizationStatus.CATEGORIZED);
        Transaction saved = transactionRepository.save(transaction);
        log.info("User {} set category {} on transaction {}", userId, categoryId, transactionId);
        return ResponseConverter.toTransactionResponse(saved);
    }

    /** Refunds reverse an expense, so they file under expense categories; transfers may use either. */
    static boolean isCompatible(TransactionType txType, Category.CategoryType categoryType) {
        return switch (txType) {
            case EXPENSE, REFUND -> categoryType == Category.CategoryType.EXPENSE;
            case INCOME -> categoryType == Category.CategoryType.INCOME;
            case TRANSFER -> true;
        };
    }

    private Transaction findOwned(UUID userId, UUID transactionId) {
        return transactionRepository.findByIdAndUserId(transactionId, userId)
                .orElseThrow(() -> new TransactionNotFoundException(transactionId));
    }

    private static void validateRange(LocalDate from, LocalDate to) {
        if (from != null && to != null && from.isAfter(to)) {
            throw new InvalidRequestException("from must not be after to");
        }
    }
}
