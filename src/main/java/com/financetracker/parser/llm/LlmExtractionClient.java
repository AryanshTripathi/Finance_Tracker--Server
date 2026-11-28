package com.financetracker.parser.llm;

public interface LlmExtractionClient {
    LlmExtractionResultRecord extract(String sender, String bodyText);
}
