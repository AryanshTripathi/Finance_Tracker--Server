package com.financetracker.gmail.dto;

import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.List;

public record GmailMessageListResponse(
        List<GmailMessageRef> messages,
        @JsonProperty("nextPageToken") String nextPageToken,
        @JsonProperty("resultSizeEstimate") Integer resultSizeEstimate
) {}
