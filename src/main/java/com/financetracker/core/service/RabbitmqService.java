package com.financetracker.core.service;

import com.financetracker.config.RabbitmqConfig;
import com.financetracker.core.dto.LlmRetryParseEvent;
import com.financetracker.core.dto.TransactionIngestedEvent;
import com.financetracker.core.model.OutboxEvent;
import com.financetracker.core.repository.OutboxRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import tools.jackson.databind.ObjectMapper;

import java.time.Instant;
import java.util.List;

@Service
public class RabbitmqService {
    private static final Logger log = LoggerFactory.getLogger(RabbitmqService.class);

    private final RabbitTemplate rabbitTemplate;
    private final OutboxRepository outboxRepository;
    private final ObjectMapper objectMapper;

    RabbitmqService(RabbitTemplate rabbitTemplate,
                    OutboxRepository outboxRepository,
                    ObjectMapper objectMapper)
    {
        this.rabbitTemplate = rabbitTemplate;
        this.outboxRepository = outboxRepository;
        this.objectMapper = objectMapper;
    }

    public void publishNewTransactionEvent(TransactionIngestedEvent event) {
        log.info("Publishing event to exchange {} with routing key {}: {}",
                RabbitmqConfig.TRANSACTIONS_EXCHANGE, RabbitmqConfig.GMAIL_INGESTED_ROUTING_KEY, event);
        rabbitTemplate.convertAndSend(
                RabbitmqConfig.TRANSACTIONS_EXCHANGE,
                RabbitmqConfig.GMAIL_INGESTED_ROUTING_KEY,
                event);
    }

    public void publishLlmRetryEvent(LlmRetryParseEvent event) {
        log.info("Publishing event to exchange {} with routing key {}: {}",
                RabbitmqConfig.TRANSACTIONS_EXCHANGE, RabbitmqConfig.GMAIL_LLM_RETRY_ROUTING_KEY, event);
        rabbitTemplate.convertAndSend(
                RabbitmqConfig.TRANSACTIONS_EXCHANGE,
                RabbitmqConfig.GMAIL_LLM_RETRY_ROUTING_KEY,
                event);
    }

    @Scheduled(fixedDelay = 1000 * 5L)
    public void publishIngestedTransactions() {
        log.info("Checking outbox for unpublished events");
        List<OutboxEvent> unpublishedEvents = outboxRepository.findByIsPublishedFalseAndEventTypeNot("LLM_ERROR_OCCURRED");
        if(unpublishedEvents.isEmpty()) {
            log.debug("No unpublished outbox events found");
            return;
        }

        for(OutboxEvent event : unpublishedEvents) {
            if(event.getEventType().equals("GMAIL_TRANSACTION_INGESTED")) {
                TransactionIngestedEvent eventRecord = objectMapper.readValue(
                        event.getPayload(), TransactionIngestedEvent.class
                );
                publishNewTransactionEvent(eventRecord);
                event.setPublishedAt(Instant.now());
                event.setPublished(true);
                outboxRepository.save(event);
                log.info("Marked outbox event {} as published", event.getId());
            } else {
                log.warn("Skipping outbox event {} with unhandled event type {}", event.getId(), event.getEventType());
            }
        }
    }
}
