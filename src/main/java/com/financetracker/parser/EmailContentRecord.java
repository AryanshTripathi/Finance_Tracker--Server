package com.financetracker.parser;

import java.time.Instant;

public record EmailContentRecord(
        String sender,
        String subject,
        String bodyText,
        Instant receivedAt
) {}
