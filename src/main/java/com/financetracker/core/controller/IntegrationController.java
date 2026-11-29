package com.financetracker.core.controller;

import com.financetracker.core.dto.IntegrationStatusResponse;
import com.financetracker.core.service.IntegrationService;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

@RestController
public class IntegrationController {
    private final IntegrationService integrationService;

    IntegrationController(IntegrationService integrationService) {
        this.integrationService = integrationService;
    }

    @GetMapping("/integrations")
    IntegrationStatusResponse status(@AuthenticationPrincipal UUID userId) {
        return integrationService.getStatus(userId);
    }
}
