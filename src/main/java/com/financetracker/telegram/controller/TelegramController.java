package com.financetracker.telegram.controller;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.financetracker.core.dto.TransactionIngestedEvent;
import com.financetracker.core.service.RabbitmqService;
import com.financetracker.telegram.dto.TelegramLinkRequest;
import com.financetracker.telegram.service.TelegramPollingService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

@RestController
public class TelegramController {
private static final Logger log = LoggerFactory.getLogger(TelegramController.class);
private final TelegramPollingService telegramPollingService;

    public TelegramController(TelegramPollingService telegramPollingService) {
        this.telegramPollingService = telegramPollingService;
    }

    private record SendMessagePayload(
        @JsonProperty("transaction_id")
        UUID transactionId
    ) {};

    @PostMapping("/telegram/link")
    ResponseEntity<Void> connectWithTelegramBot(@AuthenticationPrincipal UUID userId, @RequestBody TelegramLinkRequest linkPayload) {
        log.info("Linking telegram for user {}", userId);
        boolean isBotInitialized = telegramPollingService.handleTelegramConnection(userId, linkPayload);
        log.info("Telegram link result for user {}: {}", userId, isBotInitialized);
        return ResponseEntity.noContent().build();
    }

    @DeleteMapping("/telegram/link")
    ResponseEntity<Void> disconnectTelegramBot(@AuthenticationPrincipal UUID userId) {
        telegramPollingService.unlinkTelegram(userId);
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/telegram/sendMessage")
    ResponseEntity<Void> sendMockMessage(@AuthenticationPrincipal UUID userId, @RequestBody SendMessagePayload messagePayload ) {
        log.info("Sending mock categorization message to user {} for transaction {}", userId, messagePayload.transactionId());
        TransactionIngestedEvent event = new TransactionIngestedEvent(
                userId, messagePayload.transactionId
        );
        telegramPollingService.pollRabbitMqMessage(event);
        return ResponseEntity.noContent().build();
    }
}
