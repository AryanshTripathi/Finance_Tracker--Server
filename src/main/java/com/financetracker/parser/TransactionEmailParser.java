package com.financetracker.parser;

import com.financetracker.parser.llm.LlmExtractionClient;
import com.financetracker.parser.llm.LlmExtractionResultRecord;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.temporal.TemporalAccessor;
import java.util.Locale;
import java.util.Optional;

@Service
public class TransactionEmailParser {
    private final LlmExtractionClient llmExtractionClient;

    public TransactionEmailParser(LlmExtractionClient llmExtractionClient) {
        this.llmExtractionClient = llmExtractionClient;
    }

    public Optional<ParsedTransactionRecord> parse(EmailContentRecord emailDetails) {
        if(!isSenderBank(emailDetails.sender())) {
            return Optional.empty();
        }

        LlmExtractionResultRecord extractionResult = llmExtractionClient.extract(emailDetails.sender(), emailDetails.bodyText());

        // Returning if llm couldn't process properly.
        //TODO: Consolidate this check
        if(extractionResult == null || extractionResult.amount() == null) {
            return Optional.empty();
        }

        // TODO: Store user's timezone in users db and set the zone as per user
        DateTimeFormatter formatter = DateTimeFormatter.ofPattern(extractionResult.dateFormatPattern());
        TemporalAccessor parsed = formatter.parseBest(extractionResult.transactionDateRaw(), LocalDateTime::from, LocalDate::from);
        LocalDateTime localDateTime = parsed instanceof LocalDateTime dt
                ? dt
                : ((LocalDate) parsed).atStartOfDay();
        Instant transactionDate = localDateTime.atZone(ZoneId.of("Asia/Kolkata")).toInstant();

        return Optional.of(new ParsedTransactionRecord(
                extractionResult.amount(),
                extractionResult.currency(),
                extractionResult.merchant(),
                transactionDate,
                extractionResult.type(),
                extractionResult.externalRefId()
        ));

    }

    private boolean isSenderBank(String sender) {
        return sender != null && sender.toLowerCase().contains("bank");
    }
}
