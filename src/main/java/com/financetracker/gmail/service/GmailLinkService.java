package com.financetracker.gmail.service;

import com.financetracker.exception.CodeExpiredException;
import com.financetracker.exception.OAuthStateNotFoundException;
import com.financetracker.gmail.GmailClient;
import com.financetracker.gmail.dto.GmailTokenResponse;
import com.financetracker.gmail.model.GmailLink;
import com.financetracker.gmail.model.OAuthToken;
import com.financetracker.gmail.repository.GmailLinkRepository;
import com.financetracker.gmail.repository.GmailSyncStateRepository;
import com.financetracker.gmail.repository.OAuthTokenRepository;
import com.financetracker.exception.GmailNotLinkedException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

@Service
public class GmailLinkService {
    private static final Logger log = LoggerFactory.getLogger(GmailLinkService.class);

    private final GmailLinkRepository gmailLinkRepository;
    private final OAuthTokenRepository oAuthTokenRepository;
    private final GmailSyncStateRepository gmailSyncStateRepository;
    private final GmailClient gmailClient;

    public GmailLinkService(GmailLinkRepository gmailLinkRepository,
                            GmailClient gmailClient,
                            OAuthTokenRepository oAuthTokenRepository,
                            GmailSyncStateRepository gmailSyncStateRepository) {
        this.gmailLinkRepository = gmailLinkRepository;
        this.oAuthTokenRepository = oAuthTokenRepository;
        this.gmailSyncStateRepository = gmailSyncStateRepository;
        this.gmailClient = gmailClient;
    }

    public String initiateLink(UUID userId) {
        Instant expiresAt = Instant.now().plus(5, ChronoUnit.MINUTES);
        GmailLink linkRequest = new GmailLink(userId, expiresAt);
        gmailLinkRepository.save(linkRequest);
        return gmailClient.buildAuthorizationUrl(linkRequest.getId());
    }

    public void handleCallback(UUID state, String code) {
        GmailLink gmailLink = gmailLinkRepository.findById(state).orElseThrow(() -> new OAuthStateNotFoundException(state));
        UUID userId = gmailLink.getUserId();

        if(gmailLink.getExpiresAt().isAfter(Instant.now())) {
            GmailTokenResponse response = gmailClient.exchangeCodeForTokens(code);
            OAuthToken oAuthToken = oAuthTokenRepository.findByUserId(userId).orElse(new OAuthToken(userId, null));
            oAuthToken.setOAuthRefreshToken(response.refreshToken());
            oAuthToken.setEmail(fetchInboxAddress(response.accessToken()));
            oAuthTokenRepository.save(oAuthToken);
            gmailLinkRepository.delete(gmailLink);
        } else {
            gmailLinkRepository.delete(gmailLink);
            throw new CodeExpiredException("Gmail Auth Link Expired. Please try again");
        }
    }

    /**
     * Disconnects Gmail: forgets the refresh token and the sync cursor, so a later re-link starts
     * with a fresh bootstrap from the new link time. Already-ingested transactions are kept.
     */
    @Transactional
    public void unlink(UUID userId) {
        OAuthToken token = oAuthTokenRepository.findByUserId(userId)
                .orElseThrow(() -> new GmailNotLinkedException("Gmail is not linked"));

        try {
            gmailClient.revokeToken(token.getOAuthRefreshToken());
        } catch (Exception e) {
            // Best effort: the token may already be revoked/expired on Google's side. Either way we drop it locally.
            log.warn("Failed to revoke Gmail token for user {}: {}", userId, e.getMessage());
        }

        gmailSyncStateRepository.findByUserId(userId).ifPresent(gmailSyncStateRepository::delete);
        oAuthTokenRepository.delete(token);
        log.info("Gmail unlinked for user {}", userId);
    }

    /** Display-only, so failure to read it must not fail the link itself. */
    private String fetchInboxAddress(String accessToken) {
        try {
            return gmailClient.getProfile(accessToken).emailAddress();
        } catch (Exception e) {
            log.warn("Could not read Gmail profile address after linking: {}", e.getMessage());
            return null;
        }
    }
}
