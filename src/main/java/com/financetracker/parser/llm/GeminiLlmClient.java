package com.financetracker.parser.llm;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import com.financetracker.core.model.Transaction;
import org.springframework.http.MediaType;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

@Component
public class GeminiLlmClient implements LlmExtractionClient{
    private final RestClient restClient = RestClient.builder()
            .baseUrl("https://generativelanguage.googleapis.com")
            .build();
    private final String apiKey;
    private final String model;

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
        Map<String, Object> response = restClient.post()
                .uri("/v1beta/models/{model}:generateContent?key={apiKey}", model, apiKey)
                .contentType(MediaType.APPLICATION_JSON)
                .body(buildRequestBody(sender, bodyText))
                .retrieve()
                .body(Map.class);

        return parseFunctionCallResult(response);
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
                Map.entry("amount", Map.of("type", "NUMBER")),
                Map.entry("currency", Map.of("type", "STRING")),
                Map.entry("merchant", Map.of("type", "STRING")),
                Map.entry("transactionDateRaw", Map.of("type", "STRING")),
                Map.entry("dateFormatPattern", Map.of("type", "STRING")),
                Map.entry("type", Map.of("type", "STRING", "enum", List.of("INCOME", "EXPENSE", "TRANSFER", "REFUND"))),
                Map.entry("externalRefId", Map.of("type", "STRING"))
        );

        return Map.of(
                "name", FUNCTION_NAME,
                "description", "Structured extraction of a bank transaction email.",
                "parameters", Map.of(
                        "type", "OBJECT",
                        "properties", properties,
                        "required", List.of("isTransactionEmail")
                )
        );
    }

    @SuppressWarnings("unchecked")
    private LlmExtractionResultRecord parseFunctionCallResult(Map<String, Object> response) {
        List<Map<String, Object>> candidates = (List<Map<String, Object>>) response.get("candidates");
        Map<String, Object> content = (Map<String, Object>) candidates.get(0).get("content");
        List<Map<String, Object>> parts = (List<Map<String, Object>>) content.get("parts");
        Map<String, Object> functionCall = parts.stream()
                .filter(p -> p.containsKey("functionCall"))
                .map(p -> (Map<String, Object>) p.get("functionCall"))
                .findFirst()
                .orElseThrow(() -> new IllegalStateException("No functionCall part in Gemini response"));

        Map<String, Object> args = (Map<String, Object>) functionCall.get("args");

        if (!Boolean.TRUE.equals(args.get("isTransactionEmail"))) {
            return null;
        }

        return new LlmExtractionResultRecord(
                args.get("amount") != null ? new BigDecimal(args.get("amount").toString()) : null,
                (String) args.getOrDefault("currency", "INR"),
                (String) args.get("merchant"),
                (String) args.get("transactionDateRaw"),
                (String) args.get("dateFormatPattern"),
                args.get("type") != null ? Transaction.TransactionType.valueOf((String) args.get("type")) : null,
                (String) args.get("externalRefId")
        );
    }
}
