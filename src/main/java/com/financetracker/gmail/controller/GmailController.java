package com.financetracker.gmail.controller;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.financetracker.gmail.service.GmailHandlerService;
import com.financetracker.gmail.service.GmailLinkService;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

@RestController
public class GmailController {
    private final GmailLinkService gmailLinkService;
    private final GmailHandlerService handlerService;

    private record GmailFetchPayloadDto(
        Instant from,
        Instant to,
        @JsonProperty("send_telegram_message")
        boolean isTelegramCategorizationRequired
    ) {};

    public GmailController(GmailLinkService gmailLinkService, GmailHandlerService handlerService) {
        this.gmailLinkService = gmailLinkService;
        this.handlerService = handlerService;
    }

    @PostMapping("/gmail/link/init")
    ResponseEntity<Map<String, String>> initiateGmailLink(@AuthenticationPrincipal UUID userId) {
        String authorizationUrl = gmailLinkService.initiateLink(userId);
        return ResponseEntity.ok(Map.of("authorizationUrl", authorizationUrl));
    }

    @GetMapping("/gmail/callback")
    ResponseEntity<String> handleOauthCallback(
            @RequestParam UUID state,
            @RequestParam(required = false) String code,
            @RequestParam(required = false) String error
    )
    {
        if(error != null) {
            return ResponseEntity.ok("Gmail linking was cancelled.");
        }

        gmailLinkService.handleCallback(state, code);
        return ResponseEntity.ok("Gmail account linked successfully! You can close this tab.");
    }

    @PostMapping("/gmail/fetch")
    ResponseEntity<Void> fetchMailsInRange(@AuthenticationPrincipal UUID userId,
                                           @RequestBody GmailFetchPayloadDto payload
                                           ) {
        Instant from = payload.from();
        Instant to = payload.to();
        boolean isTelegramCategorizationRequired = payload.isTelegramCategorizationRequired();
        handlerService.processMailInRange(userId, from, to, isTelegramCategorizationRequired);
        return ResponseEntity.status(200).build();
    }
}