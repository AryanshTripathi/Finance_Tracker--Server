package com.financetracker.gmail.controller;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.financetracker.exception.CodeExpiredException;
import com.financetracker.exception.OAuthStateNotFoundException;
import com.financetracker.gmail.service.GmailHandlerService;
import com.financetracker.gmail.service.GmailLinkService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.util.UriComponentsBuilder;

import java.net.URI;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;

@RestController
public class GmailController {
    private static final Logger log = LoggerFactory.getLogger(GmailController.class);
    private static final String CALLBACK_PATH = "/oauth/gmail/callback";

    private final GmailLinkService gmailLinkService;
    private final GmailHandlerService handlerService;
    private final String frontendUrl;

    private record GmailFetchPayloadDto(
        Instant from,
        Instant to,
        @JsonProperty("send_telegram_message")
        boolean isTelegramCategorizationRequired
    ) {};

    public GmailController(GmailLinkService gmailLinkService,
                           GmailHandlerService handlerService,
                           @Value("${app.frontend-url}") String frontendUrl) {
        this.gmailLinkService = gmailLinkService;
        this.handlerService = handlerService;
        this.frontendUrl = frontendUrl;
    }

    @PostMapping("/gmail/link/init")
    ResponseEntity<Map<String, String>> initiateGmailLink(@AuthenticationPrincipal UUID userId) {
        String authorizationUrl = gmailLinkService.initiateLink(userId);
        return ResponseEntity.ok(Map.of("authorizationUrl", authorizationUrl));
    }

    /**
     * Google redirects the browser here. This is a top-level navigation, not an API call, so
     * every outcome becomes a redirect back to the web app rather than a JSON/plain-text body.
     * `state` is a String (not UUID) so a tampered value lands in the error redirect instead of a 400 page.
     */
    @GetMapping("/gmail/callback")
    ResponseEntity<Void> handleOauthCallback(
            @RequestParam(required = false) String state,
            @RequestParam(required = false) String code,
            @RequestParam(required = false) String error
    )
    {
        if(error != null) {
            log.info("Gmail OAuth consent not granted: {}", error);
            return redirectToFrontend("cancelled", null);
        }
        if(state == null || code == null) {
            return redirectToFrontend("error", "The link request was incomplete. Please try again.");
        }

        try {
            gmailLinkService.handleCallback(UUID.fromString(state), code);
            return redirectToFrontend("success", null);
        } catch (IllegalArgumentException | OAuthStateNotFoundException e) {
            return redirectToFrontend("error", "This link request is invalid or was already used. Please try again.");
        } catch (CodeExpiredException e) {
            return redirectToFrontend("error", "The link request expired. Please try again.");
        } catch (Exception e) {
            log.error("Gmail OAuth callback failed", e);
            return redirectToFrontend("error", "Something went wrong while connecting Gmail. Please try again.");
        }
    }

    @DeleteMapping("/gmail/link")
    ResponseEntity<Void> unlinkGmail(@AuthenticationPrincipal UUID userId) {
        gmailLinkService.unlink(userId);
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/gmail/sync")
    ResponseEntity<Void> syncNow(@AuthenticationPrincipal UUID userId) {
        handlerService.syncUser(userId);
        return ResponseEntity.noContent().build();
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

    private ResponseEntity<Void> redirectToFrontend(String status, String message) {
        UriComponentsBuilder builder = UriComponentsBuilder.fromUriString(frontendUrl)
                .path(CALLBACK_PATH)
                .queryParam("status", status);
        if(message != null) {
            builder.queryParam("message", message);
        }
        URI location = builder.encode().build().toUri();
        return ResponseEntity.status(302).location(location).build();
    }
}
