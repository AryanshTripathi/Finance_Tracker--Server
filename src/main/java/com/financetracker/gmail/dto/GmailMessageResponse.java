package com.financetracker.gmail.dto;

import java.util.List;

public record GmailMessageResponse(
        String id,
        String threadId,
        String snippet,
        String internalDate,
        MessagePart payload
) {
    public record MessagePart(String mimeType, List<Header> headers, MessageBody body, List<MessagePart> parts) {}
    public record Header(String name, String value) {}
    public record MessageBody(Integer size, String data) {}
}
