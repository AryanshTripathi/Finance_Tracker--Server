package com.financetracker.core.model;

import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.Setter;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Instant;
import java.util.UUID;

@Entity
@Getter
@Setter
@Table(name = "outbox_event")
public class OutboxEvent {
    @Id
    @GeneratedValue
    private UUID id;

    private String eventType;

    @JdbcTypeCode(SqlTypes.JSON)
    private String payload;

    private boolean isPublished;
    private Instant publishedAt;

    @CreationTimestamp
    private Instant createdAt;
}
