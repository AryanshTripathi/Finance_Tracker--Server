package com.financetracker.core.dto;

import java.util.UUID;

public record MeResponse(
    UUID id,
    String email,
    String displayName
) {}
