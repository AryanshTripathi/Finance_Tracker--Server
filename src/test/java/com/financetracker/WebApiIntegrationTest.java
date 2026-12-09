package com.financetracker;

import com.financetracker.core.model.Transaction;
import com.financetracker.core.model.Transaction.CategorizationStatus;
import com.financetracker.core.model.Transaction.TransactionType;
import com.financetracker.core.model.User;
import com.financetracker.core.repository.TransactionRepository;
import com.financetracker.core.repository.UserRepository;
import com.financetracker.gmail.GmailClient;
import com.financetracker.gmail.dto.GmailHistoryListResponse;
import com.financetracker.gmail.dto.GmailProfileResponse;
import com.financetracker.gmail.dto.GmailTokenResponse;
import com.financetracker.gmail.model.GmailLink;
import com.financetracker.gmail.model.GmailSyncState;
import com.financetracker.gmail.model.OAuthToken;
import com.financetracker.gmail.repository.GmailLinkRepository;
import com.financetracker.gmail.repository.GmailSyncStateRepository;
import com.financetracker.gmail.repository.OAuthTokenRepository;
import com.financetracker.telegram.TelegramClient;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.*;
import static org.hamcrest.Matchers.startsWith;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/**
 * End-to-end tests for the endpoints the web dashboard uses: real Postgres (Testcontainers + Flyway),
 * real security/JWT, external clients (Gmail, Telegram) mocked, background pollers off.
 */
@Import(TestcontainersConfiguration.class)
@AutoConfigureMockMvc
@SpringBootTest(properties = {
        "app.scheduling.enabled=false",
        "spring.rabbitmq.listener.simple.auto-startup=false",
        "spring.docker.compose.enabled=false",
        "app.frontend-url=http://localhost:5173",
        "jwt.secret=dGVzdC1zZWNyZXQtdGVzdC1zZWNyZXQtdGVzdC1zZWNyZXQtMTIzNDU2Nzg5MA==",
        "telegram.bot_token=test",
        "gmail.client-id=test",
        "gmail.client-secret=test",
        "gmail.redirect-uri=http://localhost:8080/gmail/callback",
        "gemini.api-key=test",
})
class WebApiIntegrationTest {

    @Autowired MockMvc mvc;
    @Autowired UserRepository userRepository;
    @Autowired TransactionRepository transactionRepository;
    @Autowired OAuthTokenRepository oAuthTokenRepository;
    @Autowired GmailSyncStateRepository gmailSyncStateRepository;
    @Autowired GmailLinkRepository gmailLinkRepository;

    @MockitoBean GmailClient gmailClient;
    @MockitoBean TelegramClient telegramClient;

    private final LocalDate today = LocalDate.now();
    private String tokenA;
    private String tokenB;
    private UUID userA;
    private UUID userB;

    @BeforeEach
    void setUp() throws Exception {
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        tokenA = registerAndLogin("Alice", "alice-" + suffix + "@example.com");
        tokenB = registerAndLogin("Bob", "bob-" + suffix + "@example.com");
        userA = userRepository.findByEmail("alice-" + suffix + "@example.com").orElseThrow().getId();
        userB = userRepository.findByEmail("bob-" + suffix + "@example.com").orElseThrow().getId();
    }

    // ---------------------------------------------------------------- health

    @Test
    void healthEndpointsArePublicWithoutDetails() throws Exception {
        mvc.perform(get("/actuator/health/ping"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UP"));
        // Full health is reachable anonymously: component statuses yes, details (hosts, versions) no.
        mvc.perform(get("/actuator/health"))
                .andExpect(jsonPath("$.status").exists())
                .andExpect(jsonPath("$.components.db.status").exists())
                .andExpect(jsonPath("$.components.db.details").doesNotExist());
        // Everything else under /actuator stays protected.
        mvc.perform(get("/actuator")).andExpect(status().isUnauthorized());
    }

    // ---------------------------------------------------------------- CORS

    @Test
    void corsPreflightFromDashboardOriginIsAllowedWithoutAuth() throws Exception {
        mvc.perform(options("/transactions")
                        .header("Origin", "http://localhost:5173")
                        .header("Access-Control-Request-Method", "PATCH")
                        .header("Access-Control-Request-Headers", "authorization,content-type"))
                .andExpect(status().isOk())
                .andExpect(header().string("Access-Control-Allow-Origin", "http://localhost:5173"))
                .andExpect(header().string("Access-Control-Allow-Methods", containsString("PATCH")))
                .andExpect(header().string("Access-Control-Allow-Headers", containsString("authorization")));
    }

    @Test
    void corsHeadersOnActualAndUnauthorizedResponses() throws Exception {
        mvc.perform(as(tokenA, get("/me")).header("Origin", "http://localhost:5173"))
                .andExpect(status().isOk())
                .andExpect(header().string("Access-Control-Allow-Origin", "http://localhost:5173"));
        // The client must be able to read a 401 cross-origin to know the session expired.
        mvc.perform(get("/me").header("Origin", "http://localhost:5173"))
                .andExpect(status().isUnauthorized())
                .andExpect(header().string("Access-Control-Allow-Origin", "http://localhost:5173"));
    }

    @Test
    void corsRejectsUnknownOrigin() throws Exception {
        mvc.perform(options("/transactions")
                        .header("Origin", "https://evil.example.com")
                        .header("Access-Control-Request-Method", "GET"))
                .andExpect(status().isForbidden())
                .andExpect(header().doesNotExist("Access-Control-Allow-Origin"));
    }

    // ---------------------------------------------------------------- auth / me

    @Test
    void unauthenticatedRequestsGet401() throws Exception {
        mvc.perform(get("/transactions")).andExpect(status().isUnauthorized());
        mvc.perform(get("/me")).andExpect(status().isUnauthorized());
    }

    @Test
    void meAndChangePassword() throws Exception {
        mvc.perform(as(tokenA, get("/me")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.displayName").value("Alice"))
                .andExpect(jsonPath("$.id").value(userA.toString()))
                .andExpect(jsonPath("$.passwordHash").doesNotExist());

        mvc.perform(as(tokenA, put("/me/password")).content("""
                        {"currentPassword":"wrong-password","newPassword":"brand-new-pass"}"""))
                .andExpect(status().isBadRequest())   // 400, never 401 (the UI would log the user out)
                .andExpect(jsonPath("$.errorMessage").value("Current password is incorrect"));

        mvc.perform(as(tokenA, put("/me/password")).content("""
                        {"currentPassword":"password123","newPassword":"short"}"""))
                .andExpect(status().isBadRequest());

        mvc.perform(as(tokenA, put("/me/password")).content("""
                        {"currentPassword":"password123","newPassword":"brand-new-pass"}"""))
                .andExpect(status().isNoContent());

        String email = userRepository.findById(userA).orElseThrow().getEmail();
        mvc.perform(post("/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"" + email + "\",\"password\":\"brand-new-pass\"}"))
                .andExpect(status().isOk());
    }

    // ---------------------------------------------------------------- transactions

    @Test
    void listIsScopedFilteredSortedAndPaged() throws Exception {
        Transaction older = tx(userA, "100.00", TransactionType.EXPENSE, today.minusDays(2), "Older");
        Transaction newer = tx(userA, "50.00", TransactionType.EXPENSE, today, "Newer");
        tx(userA, "1000.00", TransactionType.INCOME, today, "Salary");
        tx(userA, "9.00", TransactionType.EXPENSE, today.minusYears(1), "Last year");
        tx(userB, "77.00", TransactionType.EXPENSE, today, "Bob's coffee");

        mvc.perform(as(tokenA, get("/transactions")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalItems").value(4))
                .andExpect(jsonPath("$.items[*].counterParty", not(hasItem("Bob's coffee"))))
                .andExpect(jsonPath("$.items[*].userId").doesNotExist())
                .andExpect(jsonPath("$.items[0].transactionDate").value(today.toString()));

        mvc.perform(as(tokenA, get("/transactions"))
                        .param("from", today.minusDays(7).toString()).param("to", today.toString())
                        .param("type", "EXPENSE"))
                .andExpect(jsonPath("$.totalItems").value(2))
                .andExpect(jsonPath("$.items[0].id").value(newer.getId().toString()))
                .andExpect(jsonPath("$.items[1].id").value(older.getId().toString()))
                .andExpect(jsonPath("$.items[0].amount").value(50.0));

        mvc.perform(as(tokenA, get("/transactions")).param("size", "1").param("page", "1"))
                .andExpect(jsonPath("$.items", hasSize(1)))
                .andExpect(jsonPath("$.page").value(1))
                .andExpect(jsonPath("$.size").value(1))
                .andExpect(jsonPath("$.totalPages").value(4));

        mvc.perform(as(tokenA, get("/transactions")).param("size", "100000"))
                .andExpect(jsonPath("$.size").value(100));

        mvc.perform(as(tokenA, get("/transactions")).param("status", "UNCATEGORIZED").param("uncategorized", "true"))
                .andExpect(jsonPath("$.totalItems").value(4));
    }

    @Test
    void listRejectsBadInput() throws Exception {
        mvc.perform(as(tokenA, get("/transactions")).param("type", "NONSENSE"))
                .andExpect(status().isBadRequest());
        mvc.perform(as(tokenA, get("/transactions")).param("from", "29-11-2026"))
                .andExpect(status().isBadRequest());
        mvc.perform(as(tokenA, get("/transactions")).param("from", "2026-12-01").param("to", "2026-11-01"))
                .andExpect(status().isBadRequest());
        mvc.perform(as(tokenA, get("/transactions"))
                        .param("uncategorized", "true").param("categoryId", UUID.randomUUID().toString()))
                .andExpect(status().isBadRequest());
    }

    @Test
    void summaryExcludesTransfersAndCountsUncategorizedAllTime() throws Exception {
        tx(userA, "100.50", TransactionType.EXPENSE, today, "Groceries");
        tx(userA, "20.00", TransactionType.REFUND, today, "Refund");
        tx(userA, "1000.00", TransactionType.INCOME, today, "Salary");
        tx(userA, "5000.00", TransactionType.TRANSFER, today, "Own account");
        tx(userA, "999.00", TransactionType.EXPENSE, today.minusYears(1), "Out of range");
        tx(userB, "123.00", TransactionType.EXPENSE, today, "Bob");

        mvc.perform(as(tokenA, get("/transactions/summary"))
                        .param("from", today.withDayOfMonth(1).toString()).param("to", today.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.currency").value("INR"))
                .andExpect(jsonPath("$.totalExpense").value(100.5))
                .andExpect(jsonPath("$.totalRefund").value(20.0))
                .andExpect(jsonPath("$.totalIncome").value(1000.0))
                .andExpect(jsonPath("$.uncategorizedCount").value(5));

        mvc.perform(as(tokenB, get("/transactions/summary")))
                .andExpect(jsonPath("$.totalExpense").value(123.0));
    }

    @Test
    void cannotReadOrModifyAnotherUsersTransaction() throws Exception {
        Transaction bobs = tx(userB, "10.00", TransactionType.EXPENSE, today, "Bob");
        String food = categoryId(tokenA, "Food");

        mvc.perform(as(tokenA, get("/transactions/" + bobs.getId())))
                .andExpect(status().isNotFound());
        mvc.perform(as(tokenA, patch("/transactions/" + bobs.getId())).content("{\"categoryId\":\"" + food + "\"}"))
                .andExpect(status().isNotFound());
    }

    @Test
    void setCategoryValidatesTypeAndVisibility() throws Exception {
        Transaction expense = tx(userA, "10.00", TransactionType.EXPENSE, today, "Lunch");
        Transaction refund = tx(userA, "5.00", TransactionType.REFUND, today, "Refund");
        Transaction transfer = tx(userA, "500.00", TransactionType.TRANSFER, today, "Own account");
        String salary = categoryId(tokenA, "Salary");
        String food = categoryId(tokenA, "Food");
        String bobsCategory = createCategory(tokenB, "Bob only", "EXPENSE");

        mvc.perform(as(tokenA, patch("/transactions/" + expense.getId())).content("{\"categoryId\":\"" + salary + "\"}"))
                .andExpect(status().isBadRequest());
        mvc.perform(as(tokenA, patch("/transactions/" + expense.getId())).content("{\"categoryId\":\"" + bobsCategory + "\"}"))
                .andExpect(status().isNotFound());
        mvc.perform(as(tokenA, patch("/transactions/" + expense.getId())).content("{}"))
                .andExpect(status().isBadRequest());

        mvc.perform(as(tokenA, patch("/transactions/" + expense.getId())).content("{\"categoryId\":\"" + food + "\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.categoryId").value(food))
                .andExpect(jsonPath("$.categorizationStatus").value("CATEGORIZED"));

        mvc.perform(as(tokenA, patch("/transactions/" + refund.getId())).content("{\"categoryId\":\"" + food + "\"}"))
                .andExpect(status().isOk());
        mvc.perform(as(tokenA, patch("/transactions/" + transfer.getId())).content("{\"categoryId\":\"" + salary + "\"}"))
                .andExpect(status().isOk());
    }

    // ---------------------------------------------------------------- categories

    @Test
    void categoryLifecycle() throws Exception {
        mvc.perform(as(tokenA, get("/categories")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].isDefault").value(true))   // key must be "isDefault", not "default"
                .andExpect(jsonPath("$[0].default").doesNotExist())
                .andExpect(jsonPath("$[*].name", hasItems("Food", "Salary")));

        String pets = createCategory(tokenA, "  Pets  ", "EXPENSE");
        mvc.perform(as(tokenA, get("/categories")))
                .andExpect(jsonPath("$[?(@.id=='" + pets + "')].name").value("Pets"))
                .andExpect(jsonPath("$[?(@.id=='" + pets + "')].isDefault").value(false));
        mvc.perform(as(tokenB, get("/categories")))
                .andExpect(jsonPath("$[*].id", not(hasItem(pets))));

        // duplicates, case-insensitive, including against defaults
        mvc.perform(as(tokenA, post("/categories")).content("{\"name\":\"pets\",\"type\":\"EXPENSE\"}"))
                .andExpect(status().isConflict());
        mvc.perform(as(tokenA, post("/categories")).content("{\"name\":\"food\",\"type\":\"EXPENSE\"}"))
                .andExpect(status().isConflict());
        mvc.perform(as(tokenA, post("/categories")).content("{\"name\":\"Pets\",\"type\":\"INCOME\"}"))
                .andExpect(status().isCreated());
        mvc.perform(as(tokenA, post("/categories")).content("{\"name\":\" \",\"type\":\"EXPENSE\"}"))
                .andExpect(status().isBadRequest());

        String food = categoryId(tokenA, "Food");
        mvc.perform(as(tokenA, patch("/categories/" + food)).content("{\"name\":\"Meals\"}"))
                .andExpect(status().isForbidden());
        mvc.perform(as(tokenA, delete("/categories/" + food)))
                .andExpect(status().isForbidden());
        mvc.perform(as(tokenB, patch("/categories/" + pets)).content("{\"name\":\"Mine now\"}"))
                .andExpect(status().isNotFound());

        mvc.perform(as(tokenA, patch("/categories/" + pets)).content("{\"name\":\"Pet care\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("Pet care"));

        // deleting resets the transactions that used it
        Transaction vet = tx(userA, "40.00", TransactionType.EXPENSE, today, "Vet");
        mvc.perform(as(tokenA, patch("/transactions/" + vet.getId())).content("{\"categoryId\":\"" + pets + "\"}"))
                .andExpect(status().isOk());
        mvc.perform(as(tokenA, delete("/categories/" + pets)))
                .andExpect(status().isNoContent());
        mvc.perform(as(tokenA, get("/transactions/" + vet.getId())))
                .andExpect(jsonPath("$.categoryId").value(nullValue()))
                .andExpect(jsonPath("$.categorizationStatus").value("UNCATEGORIZED"));
    }

    // ---------------------------------------------------------------- integrations

    @Test
    void integrationsStatusAndTelegramUnlink() throws Exception {
        mvc.perform(as(tokenA, get("/integrations")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.telegram.linked").value(false))
                .andExpect(jsonPath("$.gmail.linked").value(false))
                .andExpect(jsonPath("$.gmail.email").value(nullValue()));

        User alice = userRepository.findById(userA).orElseThrow();
        alice.setTelegramChatId(424242L);
        userRepository.save(alice);

        mvc.perform(as(tokenA, get("/integrations"))).andExpect(jsonPath("$.telegram.linked").value(true));
        mvc.perform(as(tokenA, delete("/telegram/link"))).andExpect(status().isNoContent());
        verify(telegramClient).sendMessage(eq(424242L), anyString(), isNull());
        assertThat(userRepository.findById(userA).orElseThrow().getTelegramChatId()).isNull();
        mvc.perform(as(tokenA, delete("/telegram/link"))).andExpect(status().isConflict());
    }

    @Test
    void gmailCallbackRedirectsToFrontend() throws Exception {
        when(gmailClient.buildAuthorizationUrl(any())).thenReturn("https://accounts.google.com/o/oauth2/v2/auth?x=1");
        when(gmailClient.exchangeCodeForTokens("good-code"))
                .thenReturn(new GmailTokenResponse("access", "refresh", 3600L, "scope", "Bearer"));
        when(gmailClient.getProfile("access")).thenReturn(new GmailProfileResponse("alice@gmail.com", "1"));

        mvc.perform(as(tokenA, post("/gmail/link/init")))
                .andExpect(jsonPath("$.authorizationUrl").value(startsWith("https://accounts.google.com")));
        UUID state = gmailLinkRepository.findAll().stream()
                .filter(l -> l.getUserId().equals(userA)).map(GmailLink::getId).findFirst().orElseThrow();

        mvc.perform(get("/gmail/callback").param("state", state.toString()).param("error", "access_denied"))
                .andExpect(status().isFound())
                .andExpect(header().string("Location", "http://localhost:5173/oauth/gmail/callback?status=cancelled"));

        mvc.perform(get("/gmail/callback").param("state", "not-a-uuid").param("code", "x"))
                .andExpect(status().isFound())
                .andExpect(header().string("Location", startsWith("http://localhost:5173/oauth/gmail/callback?status=error&message=")));

        mvc.perform(get("/gmail/callback").param("state", UUID.randomUUID().toString()).param("code", "x"))
                .andExpect(header().string("Location", containsString("status=error")));

        mvc.perform(get("/gmail/callback").param("state", state.toString()).param("code", "good-code"))
                .andExpect(status().isFound())
                .andExpect(header().string("Location", "http://localhost:5173/oauth/gmail/callback?status=success"));

        mvc.perform(as(tokenA, get("/integrations")))
                .andExpect(jsonPath("$.gmail.linked").value(true))
                .andExpect(jsonPath("$.gmail.email").value("alice@gmail.com"));
    }

    @Test
    void gmailSyncAndDisconnect() throws Exception {
        mvc.perform(as(tokenA, post("/gmail/sync"))).andExpect(status().isConflict());
        mvc.perform(as(tokenA, delete("/gmail/link"))).andExpect(status().isConflict());

        OAuthToken token = new OAuthToken(userA, "refresh-token");
        token.setEmail("alice@gmail.com");
        oAuthTokenRepository.save(token);
        gmailSyncStateRepository.save(new GmailSyncState(userA, "100"));

        when(gmailClient.refreshAccessToken("refresh-token"))
                .thenReturn(new GmailTokenResponse("access", null, 3600L, "scope", "Bearer"));
        when(gmailClient.historyList("access", "100", null))
                .thenReturn(new GmailHistoryListResponse(null, "105", null));

        Instant before = Instant.now();
        mvc.perform(as(tokenA, post("/gmail/sync"))).andExpect(status().isNoContent());
        GmailSyncState state = gmailSyncStateRepository.findByUserId(userA).orElseThrow();
        assertThat(state.getHistoryId()).isEqualTo("105");
        assertThat(state.getLastSyncedAt()).isAfterOrEqualTo(before.minusSeconds(1));

        mvc.perform(as(tokenA, get("/integrations")))
                .andExpect(jsonPath("$.gmail.lastSyncedAt").value(notNullValue()));

        mvc.perform(as(tokenA, delete("/gmail/link"))).andExpect(status().isNoContent());
        verify(gmailClient).revokeToken("refresh-token");
        assertThat(oAuthTokenRepository.findByUserId(userA)).isEmpty();
        assertThat(gmailSyncStateRepository.findByUserId(userA)).isEmpty();
        mvc.perform(as(tokenA, get("/integrations"))).andExpect(jsonPath("$.gmail.linked").value(false));
    }

    // ---------------------------------------------------------------- helpers

    private String registerAndLogin(String name, String email) throws Exception {
        mvc.perform(post("/auth/register").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"displayName\":\"" + name + "\",\"email\":\"" + email + "\",\"plainPassword\":\"password123\"}"))
                .andExpect(status().isOk());
        String body = mvc.perform(post("/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"" + email + "\",\"password\":\"password123\"}"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        return JsonPath.read(body, "$.authToken");
    }

    private MockHttpServletRequestBuilder as(String token, MockHttpServletRequestBuilder request) {
        return request.header("Authorization", "Bearer " + token).contentType(MediaType.APPLICATION_JSON);
    }

    private Transaction tx(UUID userId, String amount, TransactionType type, LocalDate date, String counterParty) {
        Transaction t = new Transaction();
        t.setUserId(userId);
        t.setAmount(new BigDecimal(amount));
        t.setCurrency("INR");
        t.setType(type);
        t.setTransactionDate(date);
        t.setTransactionTimestamp(OffsetDateTime.of(date.atTime(12, 0), ZoneOffset.ofHoursMinutes(5, 30)));
        t.setCounterParty(counterParty);
        t.setDescription("UPI/DR/" + counterParty.toUpperCase());
        t.setSource("GMAIL");
        t.setExternalRefId(UUID.randomUUID().toString());
        t.setCategorizationStatus(CategorizationStatus.UNCATEGORIZED);
        return transactionRepository.save(t);
    }

    private String categoryId(String token, String name) throws Exception {
        String body = mvc.perform(as(token, get("/categories"))).andReturn().getResponse().getContentAsString();
        List<String> ids = JsonPath.read(body, "$[?(@.name=='" + name + "')].id");
        return ids.getFirst();
    }

    private String createCategory(String token, String name, String type) throws Exception {
        String body = mvc.perform(as(token, post("/categories"))
                        .content("{\"name\":\"" + name + "\",\"type\":\"" + type + "\"}"))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return JsonPath.read(body, "$.id");
    }
}
