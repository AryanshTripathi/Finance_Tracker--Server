package com.financetracker.gmail.service;

import com.financetracker.gmail.GmailClient;
import com.financetracker.gmail.dto.*;
import com.financetracker.gmail.model.GmailSyncState;
import com.financetracker.gmail.model.OAuthToken;
import com.financetracker.gmail.repository.GmailSyncStateRepository;
import com.financetracker.gmail.repository.OAuthTokenRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Service
public class GmailHandlerService {
    private final OAuthTokenRepository oAuthTokenRepository;
    private final GmailSyncStateRepository gmailSyncStateRepository;
    private final GmailClient gmailClient;
    private final GmailProcessorService messageProcessor;

    private static final Logger logger = LoggerFactory.getLogger(GmailHandlerService.class);

    GmailHandlerService(
            OAuthTokenRepository oAuthTokenRepository,
            GmailSyncStateRepository gmailSyncStateRepository,
            GmailClient gmailClient,
            GmailProcessorService gmailProcessorService
    )
    {
        this.oAuthTokenRepository = oAuthTokenRepository;
        this.gmailSyncStateRepository = gmailSyncStateRepository;
        this.gmailClient = gmailClient;
        this.messageProcessor = gmailProcessorService;
    }

    public void fetchGmailInRange(UUID userId, Instant from, Instant to, boolean sendTelegramMessage) {
        logger.info("fetchGmailInRange: Fetching gmails of given range");
        OAuthToken account = oAuthTokenRepository.findByUserId(userId)
                .orElseThrow(() -> new IllegalStateException("Gmail not linked for User: " + userId));
        String accessToken = refreshAccessToken(account.getOAuthRefreshToken());

        String query = "after:" + from.getEpochSecond() + " before:" + to.getEpochSecond();
        String pageToken = null;
        do {
            GmailMessageListResponse response = gmailClient.messagesList(accessToken, query, pageToken);
            if(response.messages() != null) {
                for(GmailMessageRef messageRef : response.messages()) {
                    messageProcessor.process(userId, accessToken, messageRef, sendTelegramMessage);
                }
            }
            pageToken = response.nextPageToken();
        } while (pageToken != null);
    }

    @Scheduled(fixedDelay = 1000 * 60 * 2L)
    public void pollAllAccounts() {
        logger.info("Polling gmail accounts to check for new mails");
        List<OAuthToken> accounts = oAuthTokenRepository.findAll();
        for(OAuthToken account : accounts) {
            try {
                UUID userId = account.getUserId();
                Optional<GmailSyncState> syncStateRecord = gmailSyncStateRepository.findByUserId(userId);
                String accessToken = refreshAccessToken(account.getOAuthRefreshToken());
                if(syncStateRecord.isPresent()) {
                    incrementalSync(userId, accessToken, syncStateRecord.get());
                } else {
                    bootstrapSync(userId, accessToken, account.getCreatedAt());
                }
            } catch (Exception e) {
                logger.error("Exception occurred while fetching syncing mails for account {}", account, e);
            }
        }
    }

    private void incrementalSync(UUID userId, String accessToken, GmailSyncState syncState) {
        logger.info("Running incremental sync for user {} from history id {}", userId, syncState.getHistoryId());
        String startHistoryId = syncState.getHistoryId();
        GmailHistoryListResponse historyListResponse = gmailClient.historyList(accessToken, startHistoryId);
        String updatedHistoryId = historyListResponse.historyId();
        syncState.setHistoryId(updatedHistoryId);
        gmailSyncStateRepository.save(syncState);

//        List<GmailMessageRef> newMessages = new ArrayList<>();
//        if (historyListResponse.history() != null) {
//            for (GmailHistoryListResponse.HistoryRecord record : history.history()) {
//                for (GmailHistoryListResponse.MessageAdded added : record.messagesAdded()) {
//                    newMessages.add(added.message());
//                }
//            }
//        }

        List<GmailMessageRef> newMessages = historyListResponse.history() != null
                ? historyListResponse.history().stream()
                .flatMap(h -> h.messagesAdded().stream())
                .map(GmailHistoryListResponse.MessageAdded::message)
                .toList()
                : List.of();

        for (GmailMessageRef messageRef : newMessages) {
            messageProcessor.process(userId, accessToken, messageRef);
        }

    }

    private void bootstrapSync(UUID userId, String accessToken, Instant linkedAt) {
        logger.info("Running bootstrap sync for user {} linked at {}", userId, linkedAt);
        // FETCH THE PROFILE AND STORE THE UPPER LIMIT FOR BACKFILLING
        GmailProfileResponse profileResponse = gmailClient.getProfile(accessToken);
        Instant profileCapturedAt = Instant.now();

        // SAVE THE PROFILE
        String historyId = profileResponse.historyId();
        GmailSyncState syncState = new GmailSyncState(userId, historyId);
        gmailSyncStateRepository.save(syncState);

        // START BACKFILLING
        if(profileCapturedAt.getEpochSecond() == linkedAt.getEpochSecond()) {
            // Search range is '0', no need to go further
            return;
        }
        String query = "after:" + linkedAt.getEpochSecond() + " before:" + profileCapturedAt.getEpochSecond();
        GmailMessageListResponse listResponse = gmailClient.messagesList(accessToken, query);

        if(listResponse.messages() != null) {
            for(GmailMessageRef messageRef : listResponse.messages()) {
                messageProcessor.process(userId, accessToken, messageRef);
            }
        }
    }

    private String refreshAccessToken(String refreshToken) {
        logger.info("Refreshing gmail access token");
        GmailTokenResponse response = gmailClient.refreshAccessToken(refreshToken);
        return response.accessToken();
    }

}
