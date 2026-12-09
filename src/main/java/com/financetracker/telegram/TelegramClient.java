package com.financetracker.telegram;

import com.financetracker.telegram.dto.InlineKeyboardMarkup;
import com.financetracker.telegram.dto.TelegramMessageRequest;
import com.financetracker.telegram.dto.TelegramMessageResponse;
import com.financetracker.telegram.dto.TelegramUpdateResponse;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.time.Duration;

@Component
public class TelegramClient {
    private final RestClient restClient;
    private final int defaultTimeout;

    @Autowired
    public TelegramClient(@Value("${telegram.bot_token}") String botToken,
                          @Value("${telegram.internal-api-timeout}") int defaultTimeout,
                          @Value("${telegram.connect-timeout:10s}") Duration connectTimeout,
                          @Value("${telegram.read-timeout:45s}") Duration readTimeout) {
        this.defaultTimeout = defaultTimeout;
        SimpleClientHttpRequestFactory httpRequestFactory = new SimpleClientHttpRequestFactory();
        httpRequestFactory.setConnectTimeout(connectTimeout);
        httpRequestFactory.setReadTimeout(readTimeout);
        this.restClient = RestClient.builder().baseUrl("https://api.telegram.org/bot" + botToken).requestFactory(httpRequestFactory).build();
    }

    public TelegramMessageResponse sendMessage(Long chat_id, String message, InlineKeyboardMarkup inlineKeyboardDetails) {
        TelegramMessageRequest telegramMessage = new TelegramMessageRequest(chat_id, message, inlineKeyboardDetails);
        TelegramMessageResponse sendMessageResponse = restClient
                .post().uri("/sendMessage").body(telegramMessage).retrieve().body(TelegramMessageResponse.class);

        return sendMessageResponse;
    }

    public TelegramMessageResponse sendMessage(TelegramMessageRequest telegramMessage) {
        TelegramMessageResponse sendMessageResponse = restClient
                .post().uri("/sendMessage").body(telegramMessage).retrieve().body(TelegramMessageResponse.class);
        return sendMessageResponse;
    }

    public TelegramUpdateResponse getUpdate(Long offset) {
        return restClient.get().uri(uriBuilder -> uriBuilder
                .path("/getUpdates")
                .queryParam("offset", offset)
                .queryParam("timeout", this.defaultTimeout)
                .build()
        ).retrieve().body(TelegramUpdateResponse.class);
    }
}











