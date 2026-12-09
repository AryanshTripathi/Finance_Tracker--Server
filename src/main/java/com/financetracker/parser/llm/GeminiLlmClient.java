package com.financetracker.parser.llm;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;
import com.financetracker.core.model.Transaction;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;

import java.math.BigDecimal;
import java.time.Duration;
import java.util.*;

@Component
public class GeminiLlmClient implements LlmExtractionClient{
    private final RestClient restClient;

    private final String apiKey;

    /** Primary model first, then fallbacks in the order they are tried. */
    private final List<String> models;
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
            @Value("${gemini.model:gemini-3.1-flash-lite}") String model,
            @Value("${gemini.fallback-models:}") String fallbackModels,
            @Value("${gemini.connect-timeout:10s}") Duration connectTimeout,
            @Value("${gemini.read-timeout:45s}") Duration readTimeout
    ) {
        if(model.isBlank()) {
            throw new IllegalStateException("gemini.model must be set");
        }
        SimpleClientHttpRequestFactory httpRequestFactory = new SimpleClientHttpRequestFactory();
        httpRequestFactory.setConnectTimeout(connectTimeout);
        httpRequestFactory.setReadTimeout(readTimeout);
        this.apiKey = apiKey;
        this.models = buildModelChain(model, fallbackModels);
        this.restClient = RestClient.builder()
                .baseUrl("https://generativelanguage.googleapis.com")
                .requestFactory(httpRequestFactory)
                .build();
        logger.info("Gemini model chain: {}", this.models);
    }

    /**
     * Tries the primary model, then each fallback in order, until one answers.
     * Falls back on rate limits, overload/server errors, unknown or retired models and network failures/timeouts.
     * Auth errors (401/403) are not retried: the same key would fail on every model.
     * If every model fails, the last error is rethrown.
     */
    @Override
    public LlmExtractionResultRecord extract(String sender, String bodyText) {
        Map<String, Object> requestBody = buildRequestBody(sender, bodyText);
        RestClientException lastFailure = null;

        for (String candidateModel : models) {
            try {
                GeminiResponse response = callModel(candidateModel, requestBody);
                logger.debug("LLM Raw Response from {}: {}", candidateModel, response);
                if (lastFailure != null) {
                    logger.info("Gemini fallback model {} answered after earlier model(s) failed", candidateModel);
                }
                return parseFunctionCallResult(response);
            } catch (RestClientResponseException e) {
                if (!shouldFallBack(e.getStatusCode())) {
                    throw e;
                }
                logger.warn("Gemini model {} failed with HTTP {}; trying next model", candidateModel, e.getStatusCode().value());
                lastFailure = e;
            } catch (ResourceAccessException e) {
                logger.warn("Gemini model {} unreachable or timed out ({}); trying next model", candidateModel, e.getMessage());
                lastFailure = e;
            }
        }
        logger.error("All Gemini models failed: {}", models);
        throw lastFailure != null
                ? lastFailure
                : new IllegalStateException("No Gemini models configured");
    }

    private GeminiResponse callModel(String modelName, Map<String, Object> requestBody) {
        return restClient.post()
                .uri("/v1beta/models/{model}:generateContent", modelName)
                .contentType(MediaType.APPLICATION_JSON)
                .header("x-goog-api-key", apiKey)
                .body(requestBody)
                .retrieve()
                .body(GeminiResponse.class);
    }

    private static boolean shouldFallBack(HttpStatusCode status) {
        int code = status.value();
        return code != 401 && code != 403;
    }

    private static List<String> buildModelChain(String primary, String fallbackModels) {
        // To ensure order and uniqueness
        LinkedHashSet<String> chain = new LinkedHashSet<>();
        chain.add(primary.trim());

        // Just for style, can use classic loop as well
        Arrays.stream(fallbackModels.split(","))
                .map(String::trim)
                .filter(name -> !name.isEmpty())
                .forEach(chain::add);

        // To keep it read-only, nothing should change this.
        return List.copyOf(chain);
    }

    private boolean validateExtractionResult(Map<String, Object> response) {
        List<String> requiredKeys = new ArrayList<>(List.of("amount"));
        for(String key : requiredKeys) {
            if(!response.containsKey(key) || response.get(key) == null) {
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
            logger.debug("Either non-transactional mail or required fields are missing from the LLM Response. Returning. Args: {}", args);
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
