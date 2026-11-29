package com.financetracker.core.service;

import com.financetracker.core.dto.IntegrationStatusResponse;
import com.financetracker.core.dto.IntegrationStatusResponse.GmailStatus;
import com.financetracker.core.dto.IntegrationStatusResponse.TelegramStatus;
import com.financetracker.core.model.User;
import com.financetracker.core.repository.UserRepository;
import com.financetracker.exception.UserNotRegisteredException;
import com.financetracker.gmail.model.GmailSyncState;
import com.financetracker.gmail.model.OAuthToken;
import com.financetracker.gmail.repository.GmailSyncStateRepository;
import com.financetracker.gmail.repository.OAuthTokenRepository;
import org.springframework.stereotype.Service;

import java.util.Optional;
import java.util.UUID;

/** Read-only view of what the user has connected. Link/unlink lives in the telegram and gmail modules. */
@Service
public class IntegrationService {
    private final UserRepository userRepository;
    private final OAuthTokenRepository oAuthTokenRepository;
    private final GmailSyncStateRepository gmailSyncStateRepository;

    IntegrationService(UserRepository userRepository,
                       OAuthTokenRepository oAuthTokenRepository,
                       GmailSyncStateRepository gmailSyncStateRepository) {
        this.userRepository = userRepository;
        this.oAuthTokenRepository = oAuthTokenRepository;
        this.gmailSyncStateRepository = gmailSyncStateRepository;
    }

    public IntegrationStatusResponse getStatus(UUID userId) {
        User user = userRepository.findById(userId).orElseThrow(() -> new UserNotRegisteredException("User not found"));
        TelegramStatus telegram = new TelegramStatus(user.getTelegramChatId() != null, null);

        Optional<OAuthToken> token = oAuthTokenRepository.findByUserId(userId);
        GmailStatus gmail = token
                .map(t -> new GmailStatus(
                        true,
                        t.getEmail(),
                        gmailSyncStateRepository.findByUserId(userId).map(GmailSyncState::getLastSyncedAt).orElse(null)))
                .orElse(new GmailStatus(false, null, null));

        return new IntegrationStatusResponse(telegram, gmail);
    }
}
