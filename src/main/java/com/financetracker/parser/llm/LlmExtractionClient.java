package com.financetracker.parser.llm;

import java.util.Map;

public interface LlmExtractionClient {
    LlmExtractionResultRecord extract(String sender, String bodyText);
}
