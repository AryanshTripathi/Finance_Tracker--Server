package com.financetracker.core.repository;

import com.financetracker.core.model.OutboxEvent;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface OutboxRepository extends JpaRepository<OutboxEvent, UUID> {
    List<OutboxEvent> findByIsPublishedFalse();
    List<OutboxEvent> findByIsPublishedFalseAndEventTypeNot(String eventType);
}
