package com.financetracker.gmail.dto;

import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.List;

public record GmailHistoryListResponse(
        List<HistoryRecord> history,
        String historyId,
        @JsonProperty("nextPageToken") String nextPageToken
) {
    public record HistoryRecord(@JsonProperty("messagesAdded") List<MessageAdded> messagesAdded) {}
    public record MessageAdded(GmailMessageRef message) {}
}
