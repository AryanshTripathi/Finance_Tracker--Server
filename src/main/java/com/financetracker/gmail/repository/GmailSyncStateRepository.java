package com.financetracker.gmail.repository;

import com.financetracker.gmail.model.GmailSyncState;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

public interface GmailSyncStateRepository extends JpaRepository<GmailSyncState, UUID> {
    Optional<GmailSyncState> findByUserId(UUID userId);
}
