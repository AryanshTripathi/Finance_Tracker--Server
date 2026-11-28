package com.financetracker.core.model;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.util.UUID;

@Entity
@Table(name = "transactions")
@Getter
@Setter
public class Transaction {
    @Id
    @GeneratedValue
    private UUID id;

    public enum TransactionType {INCOME, EXPENSE, TRANSFER, REFUND};
    public enum CategorizationStatus {UNCATEGORIZED,CATEGORIZED,AUTO_CATEGORIZED,NOTIFIED};

    private BigDecimal amount;
    private String currency;
    private LocalDate transactionDate;
    private OffsetDateTime transactionTimestamp;
    private String description;
    private String source;
    private String externalRefId;
    private String counterParty;

    @Enumerated(EnumType.STRING)
    private TransactionType type;
    @Enumerated(EnumType.STRING)
    private CategorizationStatus categorizationStatus;

    private UUID userId;
    private UUID categoryId;

    @CreationTimestamp
    private Instant createdAt;
    @UpdateTimestamp
    private Instant updatedAt;

    public Transaction() {}

    public Transaction(BigDecimal amount,
                       String currency,
                       LocalDate transactionDate,
                       String counterParty,
                       String externalRefId,
                       TransactionType type,
                       String source)
    {
        this.amount = amount;
        this.currency = currency;
        this.transactionDate = transactionDate;
        this.counterParty = counterParty;
        this.externalRefId = externalRefId;
        this.type = type;
        this.source = source;
    }

}
