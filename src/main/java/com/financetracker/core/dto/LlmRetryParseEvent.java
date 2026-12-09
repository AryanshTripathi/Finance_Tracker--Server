package com.financetracker.core.dto;

import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.UUID;

public record LlmRetryParseEvent(
        @JsonProperty("user_id")
        UUID userId,
        @JsonProperty("mail_id")
        String mailId
) {}
