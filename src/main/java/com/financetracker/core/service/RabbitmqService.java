package com.financetracker.core.service;

import com.financetracker.config.RabbitmqConfig;
import com.financetracker.core.dto.TransactionIngestedEvent;
import com.financetracker.core.model.OutboxEvent;
import com.financetracker.core.repository.OutboxRepository;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import tools.jackson.databind.ObjectMapper;

import java.time.Instant;
import java.util.List;

@Service
public class RabbitmqService {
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

    public void publishEvent(TransactionIngestedEvent event) {
        rabbitTemplate.convertAndSend(
                RabbitmqConfig.TRANSACTIONS_EXCHANGE,
                RabbitmqConfig.GMAIL_INGESTED_ROUTING_KEY,
                event);
    }

    @Scheduled(fixedDelay = 1000 * 5L)
    public void publishIngestedTransactions() {
        List<OutboxEvent> unpublishedEvents = outboxRepository.findByIsPublishedFalse();
        if(unpublishedEvents.isEmpty()) {
            // Add logging
            return;
        }

        for(OutboxEvent event : unpublishedEvents) {
            if(event.getEventType().equals("GMAIL_TRANSACTION_INGESTED")) {
                TransactionIngestedEvent eventRecord = objectMapper.readValue(
                        event.getPayload(), TransactionIngestedEvent.class
                );
                publishEvent(eventRecord);
                event.setPublishedAt(Instant.now());
                event.setPublished(true);
                outboxRepository.save(event);
            }
        }
     }
}
