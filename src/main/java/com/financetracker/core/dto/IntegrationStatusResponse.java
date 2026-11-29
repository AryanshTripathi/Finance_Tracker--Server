package com.financetracker.core.dto;

import java.time.Instant;

public record IntegrationStatusResponse(
    TelegramStatus telegram,
    GmailStatus gmail
) {
    /** username is always null for now: the bot doesn't persist it at link time. */
    public record TelegramStatus(boolean linked, String username) {}

    public record GmailStatus(boolean linked, String email, Instant lastSyncedAt) {}
}
