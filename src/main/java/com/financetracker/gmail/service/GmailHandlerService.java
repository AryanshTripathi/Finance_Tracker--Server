package com.financetracker.gmail.service;

import com.financetracker.exception.GmailNotLinkedException;
import com.financetracker.exception.SyncInProgressException;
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
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

@Service
public class GmailHandlerService {
    private final OAuthTokenRepository oAuthTokenRepository;
    private final GmailSyncStateRepository gmailSyncStateRepository;
    private final GmailClient gmailClient;
    private final GmailProcessorService messageProcessor;

    private static final Logger logger = LoggerFactory.getLogger(GmailHandlerService.class);

    /**
     * Users whose sync is running right now. The scheduler and the "Sync now" endpoint can race;
     * two concurrent syncs would process the same messages and fight over the history cursor.
     * In-memory is enough while this runs as a single instance.
     */
    private final Set<UUID> syncsInProgress = ConcurrentHashMap.newKeySet();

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

    public void processMailInRange(UUID userId, Instant from, Instant to, boolean sendTelegramMessage) {
        logger.info("processMailInRange: Processing gmails of given range");
        OAuthToken account = oAuthTokenRepository.findByUserId(userId)
                .orElseThrow(() -> new IllegalStateException("Gmail not linked for User: " + userId));
        String accessToken = refreshAccessToken(account.getOAuthRefreshToken());

        String query = "after:" + from.getEpochSecond() + " before:" + to.getEpochSecond();
        List<GmailMessageRef> messageRefs = getMessagesList(accessToken, query);

        for(GmailMessageRef messageRef : messageRefs) {
            messageProcessor.process(userId, accessToken, messageRef, sendTelegramMessage);
        }
    }

    @Scheduled(fixedDelay = 1000 * 60 * 2L)
    public void pollAllAccounts() {
        logger.info("Polling gmail accounts to check for new mails");
        List<OAuthToken> accounts = oAuthTokenRepository.findAll();
        for(OAuthToken account : accounts) {
            try {
                if(!syncAccount(account)) {
                    logger.info("Skipping scheduled sync for user {}: a sync is already running", account.getUserId());
                }
            } catch (Exception e) {
                logger.error("Exception occurred while syncing mails for user {}", account.getUserId(), e);
            }
        }
    }

    /** On-demand sync for one user ("Sync now" in the web app). Runs synchronously. */
    public void syncUser(UUID userId) {
        OAuthToken account = oAuthTokenRepository.findByUserId(userId)
                .orElseThrow(() -> new GmailNotLinkedException("Gmail is not linked"));
        if(!syncAccount(account)) {
            throw new SyncInProgressException("A sync is already running. Try again in a moment.");
        }
    }

    /** @return false if a sync for this user was already in progress (nothing was done). */
    private boolean syncAccount(OAuthToken account) {
        UUID userId = account.getUserId();
        if(!syncsInProgress.add(userId)) {
            return false;
        }
        try {
            Optional<GmailSyncState> syncStateRecord = gmailSyncStateRepository.findByUserId(userId);
            String accessToken = refreshAccessToken(account.getOAuthRefreshToken());
            if(syncStateRecord.isPresent()) {
                incrementalSync(userId, accessToken, syncStateRecord.get());
            } else {
                bootstrapSync(userId, accessToken, account.getCreatedAt());
            }
            return true;
        } finally {
            syncsInProgress.remove(userId);
        }
    }

    private void incrementalSync(UUID userId, String accessToken, GmailSyncState syncState) {
        logger.info("Running incremental sync for user {} from history id {}", userId, syncState.getHistoryId());
        String startHistoryId = syncState.getHistoryId();

        HistoryFetchResult historyResult = getHistoryList(accessToken, startHistoryId);

        List<GmailMessageRef> newMessages = historyResult.messages();
        String updatedHistoryId = historyResult.historyId();

        for (GmailMessageRef messageRef : newMessages) {
            messageProcessor.process(userId, accessToken, messageRef);
        }

        // Update historyId only after every mail is processed.
        syncState.setHistoryId(updatedHistoryId);
        syncState.setLastSyncedAt(Instant.now());
        gmailSyncStateRepository.save(syncState);
    }

    private void bootstrapSync(UUID userId, String accessToken, Instant linkedAt) {
        logger.info("Running bootstrap sync for user {} linked at {}", userId, linkedAt);
        // FETCH THE PROFILE AND STORE THE UPPER LIMIT FOR BACKFILLING
        GmailProfileResponse profileResponse = gmailClient.getProfile(accessToken);
        Instant profileCapturedAt = Instant.now();

        if(profileCapturedAt.getEpochSecond() == linkedAt.getEpochSecond()) {
            // Search range is '0', no need to go further
            return;
        }
        String query = "after:" + linkedAt.getEpochSecond() + " before:" + profileCapturedAt.getEpochSecond();
        List<GmailMessageRef> messageRefs = getMessagesList(accessToken, query);

        for(GmailMessageRef messageRef : messageRefs) {
            messageProcessor.process(userId, accessToken, messageRef);
        }


        // SAVE THE PROFILE
        String historyId = profileResponse.historyId();
        GmailSyncState syncState = new GmailSyncState(userId, historyId);
        syncState.setLastSyncedAt(Instant.now());
        gmailSyncStateRepository.save(syncState);
    }

    private List<GmailMessageRef> getMessagesList(
            String accessToken,
            String query
            ) {
        List<GmailMessageRef> gmailMessages = new ArrayList<>();
        String pageToken = null;

        do {
            GmailMessageListResponse response = gmailClient.messagesList(accessToken, query, pageToken);
            if(response.messages() != null) {
                gmailMessages.addAll(response.messages());
            }
            pageToken = response.nextPageToken();
        } while (pageToken != null);

        return gmailMessages;
    }

    private HistoryFetchResult getHistoryList(String accessToken,
                                              String startHistoryId) {
        List<GmailMessageRef> gmailMessages = new ArrayList<>();
        String pageToken = null;
        String currentHistoryId = startHistoryId;
        do {
            GmailHistoryListResponse historyListResponse = gmailClient.historyList(accessToken, startHistoryId, pageToken);
            currentHistoryId = historyListResponse.historyId();

            if (historyListResponse.history() != null) {
                for (GmailHistoryListResponse.HistoryRecord record : historyListResponse.history()) {
                    if(record.messagesAdded() != null) {
                        for (GmailHistoryListResponse.MessageAdded added : record.messagesAdded()) {
                            gmailMessages.add(added.message());
                        }
                    }
                }
            }
            pageToken = historyListResponse.nextPageToken();
        } while (pageToken != null);
        return new HistoryFetchResult(gmailMessages, currentHistoryId);
    }

    private String refreshAccessToken(String refreshToken) {
        logger.info("Refreshing gmail access token");
        GmailTokenResponse response = gmailClient.refreshAccessToken(refreshToken);
        return response.accessToken();
    }

    private record HistoryFetchResult(List<GmailMessageRef> messages, String historyId) {}

}
