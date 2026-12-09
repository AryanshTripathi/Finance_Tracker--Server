package com.financetracker;

import com.financetracker.core.model.Transaction.TransactionType;
import com.financetracker.core.model.User;
import com.financetracker.core.repository.OutboxRepository;
import com.financetracker.core.repository.TransactionRepository;
import com.financetracker.core.repository.UserRepository;
import com.financetracker.gmail.GmailClient;
import com.financetracker.gmail.dto.GmailMessageRef;
import com.financetracker.gmail.dto.GmailMessageResponse;
import com.financetracker.gmail.service.GmailProcessorService;
import com.financetracker.parser.llm.LlmExtractionClient;
import com.financetracker.parser.llm.LlmExtractionResultRecord;
import com.financetracker.telegram.TelegramClient;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Base64;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.when;

/**
 * Verifies how one Gmail message is persisted: the transaction row and its outbox event are written
 * atomically, and the (slow) Gemini call runs outside any database transaction.
 */
@Import(TestcontainersConfiguration.class)
@SpringBootTest(properties = {
        "app.scheduling.enabled=false",
        "spring.rabbitmq.listener.simple.auto-startup=false",
        "spring.docker.compose.enabled=false",
        "jwt.secret=dGVzdC1zZWNyZXQtdGVzdC1zZWNyZXQtdGVzdC1zZWNyZXQtMTIzNDU2Nzg5MA==",
        "telegram.bot_token=test",
        "gmail.client-id=test",
        "gmail.client-secret=test",
        "gmail.redirect-uri=http://localhost:8080/gmail/callback",
        "gemini.api-key=test",
})
class GmailProcessorServiceIntegrationTest {

    @Autowired GmailProcessorService processor;
    @Autowired UserRepository userRepository;
    @Autowired TransactionRepository transactionRepository;

    @MockitoBean GmailClient gmailClient;
    @MockitoBean TelegramClient telegramClient;
    @MockitoBean LlmExtractionClient llmExtractionClient;
    @MockitoSpyBean OutboxRepository outboxRepository;

    private UUID userId;

    @BeforeEach
    void setUp() {
        User user = new User();
        user.setEmail("processor-" + UUID.randomUUID() + "@example.com");
        user.setDisplayName("Processor Test");
        user.setPasswordHash("x");
        userId = userRepository.save(user).getId();
    }

    @Test
    void savesTransactionAndOutboxEventTogether() {
        String ref = stubBankEmail("msg-ok");

        processor.process(userId, "token", List.of(new GmailMessageRef("msg-ok", "t")), true);

        assertThat(transactionRepository.existsByExternalRefIdAndUserId(ref, userId)).isTrue();
        assertThat(outboxEventsMentioning(transactionIdFor(ref))).isEqualTo(1);
    }

    @Test
    void outboxFailureRollsBackTheTransactionRow() {
        String ref = stubBankEmail("msg-outbox-fails");
        doThrow(new IllegalStateException("outbox down")).when(outboxRepository).save(any());

        // The list variant swallows per-message failures, so this must not throw...
        processor.process(userId, "token", List.of(new GmailMessageRef("msg-outbox-fails", "t")), true);

        // ...and the transaction saved just before the failing outbox write must be rolled back.
        assertThat(transactionRepository.existsByExternalRefIdAndUserId(ref, userId)).isFalse();
    }

    @Test
    void llmCallRunsOutsideAnyTransaction() {
        stubBankEmail("msg-no-tx");
        AtomicBoolean txActiveDuringLlmCall = new AtomicBoolean(true);
        when(llmExtractionClient.extract(anyString(), anyString())).thenAnswer(inv -> {
            txActiveDuringLlmCall.set(TransactionSynchronizationManager.isActualTransactionActive());
            return null; // treated as "not a transaction email"
        });

        processor.process(userId, "token", List.of(new GmailMessageRef("msg-no-tx", "t")), true);

        assertThat(txActiveDuringLlmCall).isFalse();
    }

    @Test
    void oneFailingMessageDoesNotStopTheRest() {
        String okRef = stubBankEmail("msg-good");
        when(gmailClient.getMessage(anyString(), eq("msg-broken"))).thenThrow(new IllegalStateException("gmail hiccup"));

        processor.process(userId, "token",
                List.of(new GmailMessageRef("msg-broken", "t"), new GmailMessageRef("msg-good", "t")), false);

        assertThat(transactionRepository.existsByExternalRefIdAndUserId(okRef, userId)).isTrue();
    }

    // ---------------------------------------------------------------- helpers

    /** Stubs Gmail to return a bank alert for messageId and the LLM to extract it; returns its unique reference id. */
    private String stubBankEmail(String messageId) {
        String ref = "REF-" + UUID.randomUUID();
        String body = Base64.getUrlEncoder().encodeToString(
                ("Rs. 450.00 debited via UPI to SWIGGY. Ref " + ref).getBytes(StandardCharsets.UTF_8));
        GmailMessageResponse.MessagePart payload = new GmailMessageResponse.MessagePart(
                "text/plain",
                List.of(new GmailMessageResponse.Header("From", "Canara Bank <alerts@canarabank.com>"),
                        new GmailMessageResponse.Header("Subject", "Transaction alert")),
                new GmailMessageResponse.MessageBody(10, body),
                null);
        when(gmailClient.getMessage(anyString(), eq(messageId))).thenReturn(new GmailMessageResponse(
                messageId, "t", "", String.valueOf(Instant.now().toEpochMilli()), payload));
        when(llmExtractionClient.extract(anyString(), anyString())).thenReturn(new LlmExtractionResultRecord(
                new BigDecimal("450.00"), "INR", "SWIGGY", TransactionType.EXPENSE, ref));
        return ref;
    }

    private UUID transactionIdFor(String ref) {
        return transactionRepository.findAll().stream()
                .filter(t -> ref.equals(t.getExternalRefId()) && userId.equals(t.getUserId()))
                .findFirst().orElseThrow().getId();
    }

    private long outboxEventsMentioning(UUID transactionId) {
        return outboxRepository.findAll().stream()
                .filter(e -> e.getPayload() != null && e.getPayload().contains(transactionId.toString()))
                .count();
    }
}
