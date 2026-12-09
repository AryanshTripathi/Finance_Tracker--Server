package com.financetracker.parser.llm;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import com.financetracker.core.model.Transaction;
import org.springframework.http.MediaType;

import java.math.BigDecimal;
import java.util.*;

@Component
public class GeminiLlmClient implements LlmExtractionClient{
    private final RestClient restClient = RestClient.builder()
            .baseUrl("https://generativelanguage.googleapis.com")
            .build();

    private final String apiKey;
    private final String model;
    private final Logger logger = LoggerFactory.getLogger(GeminiLlmClient.class);

    private static final String FUNCTION_NAME = "extract_transaction";
    private static final String SYSTEM_PROMPT = """
              You extract structured transaction data from Indian bank/payment transaction-alert emails.
              Only report isTransactionEmail=true if this email genuinely describes a specific money movement \
              (a purchase, withdrawal, transfer, or payment with a specific amount) — not a promotional, \
              informational, or marketing email.
              """;

    public GeminiLlmClient(
            @Value("${gemini.api-key}") String apiKey,
            @Value("${gemini.model:gemini-2.5-flash}") String model
    ) {
        this.apiKey = apiKey;
        this.model = model;
    }

    @Override
    public LlmExtractionResultRecord extract(String sender, String bodyText) {
        GeminiResponse response = restClient.post()
                .uri("/v1beta/models/{model}:generateContent?key={apiKey}", model, apiKey)
                .contentType(MediaType.APPLICATION_JSON)
                .body(buildRequestBody(sender, bodyText))
                .retrieve()
                .body(GeminiResponse.class);
        logger.debug("LLM Raw Response: {}", response);
        return parseFunctionCallResult(response);
    }

    private boolean validateExtractionResult(Map<String, Object> response) {
        List<String> requiredKeys = new ArrayList<>(List.of("amount"));
        for(String key : requiredKeys) {
            if(!response.containsKey(key) && response.get(key) != null) {
                return false;
            }
        }
        return true;
    }

    private Map<String, Object> buildRequestBody(String sender, String bodyText) {
        return Map.of(
                "systemInstruction", Map.of("parts", List.of(Map.of("text", SYSTEM_PROMPT))),
                "contents", List.of(Map.of(
                        "role", "user",
                        "parts", List.of(Map.of("text", "Sender: " + sender + "\n\nEmail body:\n" + bodyText))
                )),
                "tools", List.of(Map.of("functionDeclarations", List.of(buildFunctionDeclaration()))),
                "toolConfig", Map.of("functionCallingConfig", Map.of(
                        "mode", "ANY",
                        "allowedFunctionNames", List.of(FUNCTION_NAME)
                ))
        );
    }

    private Map<String, Object> buildFunctionDeclaration() {
        Map<String, Object> properties = Map.ofEntries(
                Map.entry("isTransactionEmail", Map.of("type", "BOOLEAN")),
                Map.entry("amount", Map.of(
                        "type", "NUMBER",
                        "description", """
                                Transaction amount as a plain positive number, without currency symbols or thousands \
                                separators (e.g. "Rs. 1,299.50" -> 1299.50). Always required; use 0 if the email is not a transaction.\
                                """
                )),
                Map.entry("currency", Map.of("type", "STRING")),
                Map.entry("merchant", Map.of("type", "STRING")),
                Map.entry("type", Map.of(
                        "type", "STRING",
                        "enum", List.of("INCOME", "EXPENSE", "TRANSFER", "REFUND"),
                        "description", """
                                Direction of the money movement from the account holder's point of view. Always required. \
                                EXPENSE: money left the account to pay someone (purchase, bill, UPI/card payment, ATM withdrawal). \
                                INCOME: money received from someone else (salary, payment received, interest). \
                                REFUND: money returned for an earlier purchase (refund, reversal, cashback). \
                                TRANSFER: money moved between the holder's own accounts (self transfer, own-account IMPS/NEFT).\
                                """
                )),
                Map.entry("externalRefId", Map.of("type", "STRING"))
        );

        return Map.of(
                "name", FUNCTION_NAME,
                "description", "Structured extraction of a bank transaction email.",
                "parameters", Map.of(
                        "type", "OBJECT",
                        "properties", properties,
                        "required", List.of("isTransactionEmail", "amount", "type")
                )
        );
    }

    private LlmExtractionResultRecord parseFunctionCallResult(GeminiResponse response) {
        Optional<Map<String, Object>> args1 = Optional.ofNullable(response)
                .map(GeminiResponse::candidates).filter(c -> !c.isEmpty()).map(List::getFirst)
                .map(Candidate::content).map(Content::parts).stream().flatMap(List::stream)
                .map(Part::functionCall).filter(Objects::nonNull)
                .map(FunctionCall::args).filter(Objects::nonNull)
                .findFirst();
        if (args1.isEmpty()) {
            logger.warn("Something wrong with the LLM Response, leading to empty args map. Response: {}", response);
            return null;
        }
        Map<String, Object> args = args1.get();

        if (!Boolean.TRUE.equals(args.get("isTransactionEmail")) || !validateExtractionResult(args)) {
            return null;
        }

        logger.info("LLM Response Args: {}", args);

        LlmExtractionResultRecord resultRecord = new LlmExtractionResultRecord(
                new BigDecimal(args.get("amount").toString()),
                (String) args.getOrDefault("currency", "INR"),
                (String) args.getOrDefault("merchant", null),
                Transaction.TransactionType.valueOf((String) args.get("type")),
                (String) args.getOrDefault("externalRefId", null)
        );
        logger.info("Extracted Result: {}", resultRecord);
        return resultRecord;
    }

    // Record objects to make life easy in safely extracting API data. Supports cleaner code instead of repetitive isNull and get.
    @JsonIgnoreProperties(ignoreUnknown = true)
    record GeminiResponse(List<Candidate> candidates, PromptFeedback promptFeedback) {}
    @JsonIgnoreProperties(ignoreUnknown = true)
    record Candidate(Content content, String finishReason) {}
    @JsonIgnoreProperties(ignoreUnknown = true)
    record Content(List<Part> parts) {}
    @JsonIgnoreProperties(ignoreUnknown = true)
    record Part(FunctionCall functionCall) {}
    @JsonIgnoreProperties(ignoreUnknown = true)
    record FunctionCall(String name, Map<String, Object> args) {}
    @JsonIgnoreProperties(ignoreUnknown = true)
    record PromptFeedback(String blockReason) {}
}
