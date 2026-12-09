package com.financetracker.gmail.service;

import com.financetracker.core.dto.LlmRetryParseEvent;
import com.financetracker.core.dto.TransactionIngestedEvent;
import com.financetracker.core.model.OutboxEvent;
import com.financetracker.core.model.Transaction;
import com.financetracker.core.repository.OutboxRepository;
import com.financetracker.core.repository.TransactionRepository;
import com.financetracker.core.service.RabbitmqService;
import com.financetracker.gmail.GmailClient;
import com.financetracker.gmail.dto.GmailMessageRef;
import com.financetracker.gmail.dto.GmailMessageResponse;
import com.financetracker.parser.EmailContentRecord;
import com.financetracker.parser.ParsedTransactionRecord;
import com.financetracker.parser.TransactionEmailParser;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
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
    private static final Logger log = LoggerFactory.getLogger(GmailProcessorService.class);

    private final GmailClient gmailClient;
    private final TransactionEmailParser transactionEmailParser;
    private final TransactionRepository transactionRepository;
    private final ObjectMapper objectMapper;
    private final OutboxRepository outboxRepository;
    /**
     * Wraps only the database writes of one email. Programmatic rather than @Transactional because
     * process(..List..) calls process(..single..) on `this`, which bypasses Spring's proxy, so an
     * annotation there would silently do nothing. It also keeps the slow Gmail/Gemini calls outside
     * the transaction, so no DB connection is held while waiting on them.
     */
    private final TransactionTemplate transactionTemplate;
    private final Logger logger = LoggerFactory.getLogger(GmailProcessorService.class);

    public GmailProcessorService(
            GmailClient gmailClient,
            TransactionEmailParser transactionEmailParser,
            TransactionRepository transactionRepository,
            ObjectMapper objectMapper,
            OutboxRepository outboxRepository,
            PlatformTransactionManager transactionManager)
    {
        this.gmailClient = gmailClient;
        this.transactionEmailParser = transactionEmailParser;
        this.transactionRepository = transactionRepository;
        this.objectMapper = objectMapper;
        this.outboxRepository = outboxRepository;
        this.transactionTemplate = new TransactionTemplate(transactionManager);
    }

    public void process(UUID userId, String accessToken, List<GmailMessageRef> messageRefs, boolean sendTelegramMessage) {
        for(GmailMessageRef messageRef : messageRefs) {
            try {
                this.process(userId, accessToken, messageRef, sendTelegramMessage);
            } catch (Exception e) {
                logger.error("Encountered error while processing message: {}. Saving it to outbox", messageRef.id(), e);
                try {
                    LlmRetryParseEvent event = new LlmRetryParseEvent(userId, messageRef.id());
                    OutboxEvent outboxRecord = new OutboxEvent();
                    outboxRecord.setEventType("LLM_ERROR_OCCURRED");
                    outboxRecord.setPublished(false);
                    outboxRecord.setPayload(objectMapper.writeValueAsString(event));
                    outboxRepository.save(outboxRecord);
                } catch (Exception e2) {
                    logger.error("Encountered error while saving message: {} to the outbox", messageRef.id(), e2);
                }
            }
        }
    }

    /**
     * Fetches and parses one email (network calls, no transaction), then saves the transaction and its
     * outbox event atomically: both are written or neither is.
     */
    public void process(UUID userId, String accessToken, GmailMessageRef messageRef, boolean sendTelegramMessage) {
        log.info("Processing gmail message {} for user {} (sendTelegramMessage={})", messageRef.id(), userId, sendTelegramMessage);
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
        log.debug("Processed Mail from sender: {} - about {} - received at time: {}", sender, subject, receivedAt);

        Optional<ParsedTransactionRecord> parsedTransactionDetails =  transactionEmailParser.parse(emailContentRecord);
        log.info("Parsed transaction details for message {}: {}", messageRef.id(), parsedTransactionDetails);

        if(parsedTransactionDetails.isEmpty()) {
            log.warn("Could not parse a transaction out of gmail message {} for user {}; skipping", messageRef.id(), userId);
            //TODO: Add a retry {TBD}
            return;
        }

        ParsedTransactionRecord details = parsedTransactionDetails.get();
        transactionTemplate.executeWithoutResult(status ->
                saveTransactionAndOutbox(userId, messageRef, details, sendTelegramMessage));
    }

    /** Runs inside the transaction: any exception here rolls back both writes. */
    private void saveTransactionAndOutbox(UUID userId, GmailMessageRef messageRef,
                                          ParsedTransactionRecord details, boolean sendTelegramMessage) {
        if(isTransactionDuplicate(userId, details)) {
            log.warn("Transaction with External Reference Id: {} already exists for user: {}; skipping", details.externalRefId(), userId);
            return;
        }

        Transaction transaction = buildTransaction(userId, details);
        Transaction savedTransaction = transactionRepository.save(transaction);
        log.info("Saved transaction {} for user {} from gmail message {}", savedTransaction.getId(), userId, messageRef.id());

        if(sendTelegramMessage) {
            TransactionIngestedEvent event = new TransactionIngestedEvent(userId, savedTransaction.getId());
            OutboxEvent outboxRecord = new OutboxEvent();
            outboxRecord.setEventType("GMAIL_TRANSACTION_INGESTED");
            outboxRecord.setPublished(false);
            outboxRecord.setPayload(objectMapper.writeValueAsString(event));
            outboxRepository.save(outboxRecord);
            log.info("Created outbox event for transaction {}", savedTransaction.getId());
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
        log.info("Extracting body from {} message parts", parts == null ? 0 : parts.size());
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
        log.info("Looking for message part with mime type {}", mimeType);
        for (GmailMessageResponse.MessagePart part : parts) {
            if (mimeType.equals(part.mimeType()) && part.body() != null && part.body().data() != null) {
                return decodeBase64Url(part.body().data());
            }
        }
        return null;
    }

    private String decodeBase64Url(String data) {
        log.info("Decoding base64url encoded message part");
        return new String(Base64.getUrlDecoder().decode(data), StandardCharsets.UTF_8);
    }

    private Transaction buildTransaction(UUID userId, ParsedTransactionRecord details) {
        log.info("Building transaction for user {} from parsed details {}", userId, details);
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

    private boolean isTransactionDuplicate(UUID userId, ParsedTransactionRecord parsedTransactionRecord) {
        String externalRefId = parsedTransactionRecord.externalRefId();
        return externalRefId != null && transactionRepository.existsByExternalRefIdAndUserId(externalRefId, userId);
    }
}
