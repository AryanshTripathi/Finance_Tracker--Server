package com.financetracker.gmail.service;

import com.financetracker.core.dto.TransactionIngestedEvent;
import com.financetracker.core.model.OutboxEvent;
import com.financetracker.core.model.Transaction;
import com.financetracker.core.repository.OutboxRepository;
import com.financetracker.core.repository.TransactionRepository;
import com.financetracker.gmail.GmailClient;
import com.financetracker.gmail.dto.GmailMessageRef;
import com.financetracker.gmail.dto.GmailMessageResponse;
import com.financetracker.parser.EmailContentRecord;
import com.financetracker.parser.ParsedTransactionRecord;
import com.financetracker.parser.TransactionEmailParser;
import org.springframework.boot.jackson.autoconfigure.JacksonProperties;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.Base64;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Component
public class GmailProcessorService {
    private final GmailClient gmailClient;
    private final TransactionEmailParser transactionEmailParser;
    private final TransactionRepository transactionRepository;
    private final ObjectMapper objectMapper;
    private final OutboxRepository outboxRepository;

    public GmailProcessorService(
            GmailClient gmailClient,
            TransactionEmailParser transactionEmailParser,
            TransactionRepository transactionRepository,
            ObjectMapper objectMapper,
            OutboxRepository outboxRepository)
    {
        this.gmailClient = gmailClient;
        this.transactionEmailParser = transactionEmailParser;
        this.transactionRepository = transactionRepository;
        this.objectMapper = objectMapper;
        this.outboxRepository = outboxRepository;
    }

    public void process(UUID userId, String accessToken, GmailMessageRef messageRef) {
        process(userId, accessToken, messageRef, true);
    }

    public void process(UUID userId, String accessToken, GmailMessageRef messageRef, boolean sendTelegramMessage) {
        GmailMessageResponse message  = gmailClient.getMessage(accessToken, messageRef.id());

        String sender = extractHeader(message, "From");
        String subject = extractHeader(message, "Subject");
        String body = extractBody(message); // Preference to 'text/html' over 'text/plain'
        Instant receivedAt = Instant.ofEpochMilli(Long.parseLong(message.internalDate()));

        EmailContentRecord emailContentRecord = new EmailContentRecord(
                sender,
                subject,
                body,
                receivedAt
        );

        Optional<ParsedTransactionRecord> parsedTransactionDetails =  transactionEmailParser.parse(emailContentRecord);
        System.out.println(parsedTransactionDetails);

        if(parsedTransactionDetails.isPresent()) {
            // Create a new transaction record
            // Publish it to rabbitmq
            Transaction transaction = buildTransaction(userId, parsedTransactionDetails.get());
            Transaction savedTransaction = transactionRepository.save(transaction);
            TransactionIngestedEvent event = new TransactionIngestedEvent(userId, savedTransaction.getId());
            OutboxEvent outboxRecord = new OutboxEvent();
            outboxRecord.setEventType("GMAIL_TRANSACTION_INGESTED");
            outboxRecord.setPublished(false);
            outboxRecord.setPayload(objectMapper.writeValueAsString(event));
            outboxRepository.save(outboxRecord);
        } else {
            // Add some logging + Add for retry
        }

    }

    private String extractHeader(GmailMessageResponse message, String headerName) {
        return message.payload().headers().stream()
                .filter(h -> h.name().equalsIgnoreCase(headerName))
                .map(GmailMessageResponse.Header::value)
                .findFirst()
                .orElse(null);
    }

    private String extractBody(GmailMessageResponse message) {
        GmailMessageResponse.MessagePart payload = message.payload();
        if (payload.body() != null && payload.body().data() != null) {
            return decodeBase64Url(payload.body().data());
        }
        String body = extractBodyFromParts(payload.parts());
        return body != null ? body : "";
    }

    private String extractBodyFromParts(List<GmailMessageResponse.MessagePart> parts) {
        if (parts == null) return null;

        String htmlBody = findPartByMimeType(parts, "text/html");
        if (htmlBody != null) return htmlBody;

        String plainBody = findPartByMimeType(parts, "text/plain");
        if (plainBody != null) return plainBody;

        for (GmailMessageResponse.MessagePart part : parts) {
            if (part.parts() != null) {
                String nested = extractBodyFromParts(part.parts());
                if (nested != null) return nested;
            }
        }
        return null;
    }

    private String findPartByMimeType(List<GmailMessageResponse.MessagePart> parts, String mimeType) {
        for (GmailMessageResponse.MessagePart part : parts) {
            if (mimeType.equals(part.mimeType()) && part.body() != null && part.body().data() != null) {
                return decodeBase64Url(part.body().data());
            }
        }
        return null;
    }

    private String decodeBase64Url(String data) {
        return new String(Base64.getUrlDecoder().decode(data), StandardCharsets.UTF_8);
    }

    private Transaction buildTransaction(UUID userId, ParsedTransactionRecord details) {
        Transaction transaction = new Transaction();
        transaction.setUserId(userId);
        transaction.setAmount(details.amount());
        transaction.setCurrency(details.currency());
        transaction.setCounterParty(details.merchant());
        transaction.setType(details.type());
        transaction.setExternalRefId(details.externalRefId());
        transaction.setSource("GMAIL");
        transaction.setCategorizationStatus(Transaction.CategorizationStatus.UNCATEGORIZED);

        ZonedDateTime zonedTransactionDate = details.transactionDate().atZone(ZoneId.of("Asia/Kolkata"));
        transaction.setTransactionDate(zonedTransactionDate.toLocalDate());
        transaction.setTransactionTimestamp(zonedTransactionDate.toOffsetDateTime());

        return transaction;
    }
}
