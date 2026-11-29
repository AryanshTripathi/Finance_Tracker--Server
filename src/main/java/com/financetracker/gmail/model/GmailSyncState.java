package com.financetracker.gmail.model;

import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.Id;
import lombok.Getter;
import lombok.Setter;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;

import java.time.Instant;
import java.util.UUID;

@Entity
@Getter
@Setter
public class GmailSyncState {
    @Id
    @GeneratedValue
    private UUID id;
    private UUID userId;
    private String historyId;

    /** Last time a poll for this user completed successfully. */
    private Instant lastSyncedAt;

    @CreationTimestamp
    private Instant createdAt;
    @UpdateTimestamp
    private Instant updatedAt;

    public GmailSyncState() {}

    public GmailSyncState(UUID userId, String historyId) {
        this.userId = userId;
        this.historyId = historyId;
    }
}
