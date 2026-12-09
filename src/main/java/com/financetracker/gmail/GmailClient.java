package com.financetracker.gmail;


import com.financetracker.gmail.dto.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.RestClient;
import org.springframework.web.util.UriComponentsBuilder;

import java.net.URI;
import java.time.Duration;
import java.util.HashMap;
import java.util.UUID;

@Component
public class GmailClient {
    private final String clientId;
    private final String clientSecret;
    private final String redirectUri;
    private final RestClient restClient;
    private static final String SCOPE = "https://www.googleapis.com/auth/gmail.readonly";
    private static final String GMAIL_API_BASE = "https://gmail.googleapis.com/gmail/v1/users/me";

    public GmailClient(@Value("${gmail.client-id}") String clientId,
                       @Value("${gmail.client-secret}") String clientSecret,
                       @Value("${gmail.redirect-uri}") String redirectUri,
                       @Value("${gmail.connect-timeout:10s}") Duration connectTimeout,
                       @Value("${gmail.read-timeout:45s}") Duration readTimeout) {
        SimpleClientHttpRequestFactory httpRequestFactory = new SimpleClientHttpRequestFactory();
        httpRequestFactory.setConnectTimeout(connectTimeout);
        httpRequestFactory.setReadTimeout(readTimeout);
        this.restClient = RestClient.builder().requestFactory(httpRequestFactory).build();
        this.clientId = clientId;
        this.redirectUri = redirectUri;
        this.clientSecret = clientSecret;
    }

    public String buildAuthorizationUrl(UUID state) {
        return UriComponentsBuilder.fromUriString("https://accounts.google.com/o/oauth2/v2/auth")
                .queryParam("client_id", clientId)
                .queryParam("redirect_uri", redirectUri)
                .queryParam("response_type", "code")
                .queryParam("scope", SCOPE)
                .queryParam("access_type", "offline")
                .queryParam("prompt", "consent")
                .queryParam("state", state)
                .build()
                .toUriString();
    }

    public GmailTokenResponse exchangeCodeForTokens(String code) {
        MultiValueMap<String, String> requestBody = new LinkedMultiValueMap<>();
        requestBody.add("client_id", clientId);
        requestBody.add("client_secret", clientSecret);
        requestBody.add("code", code);
        requestBody.add("grant_type", "authorization_code");
        requestBody.add("redirect_uri", redirectUri);
        return restClient.post()
                .uri("https://oauth2.googleapis.com/token")
                .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                .body(requestBody)
                .retrieve()
                .body(GmailTokenResponse.class);
    }

    public GmailTokenResponse refreshAccessToken(String refreshToken) {
        MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
        form.add("client_id", clientId);
        form.add("client_secret", clientSecret);
        form.add("refresh_token", refreshToken);
        form.add("grant_type", "refresh_token");

        return restClient.post()
                .uri("https://oauth2.googleapis.com/token")
                .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                .body(form)
                .retrieve()
                .body(GmailTokenResponse.class);
    }

    /** Revokes the grant at Google so the app disappears from the user's connected apps. */
    public void revokeToken(String token) {
        MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
        form.add("token", token);
        restClient.post()
                .uri("https://oauth2.googleapis.com/revoke")
                .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                .body(form)
                .retrieve()
                .toBodilessEntity();
    }

    public GmailProfileResponse getProfile(String accessToken) {
        return restClient.get()
                .uri(GMAIL_API_BASE + "/profile")
                .header("Authorization", "Bearer " + accessToken)
                .retrieve()
                .body(GmailProfileResponse.class);
    }

    public GmailHistoryListResponse historyList(String accessToken, String startHistoryId, String pageToken) {
        UriComponentsBuilder builder = UriComponentsBuilder.fromUriString(GMAIL_API_BASE + "/history")
                .queryParam("startHistoryId", startHistoryId)
                .queryParam("historyTypes", "messageAdded");
        if(pageToken != null) {
            builder.queryParam("pageToken", pageToken);
        }
        URI uri = builder.encode().build().toUri();

        return restClient.get()
                .uri(uri)
                .header("Authorization", "Bearer " + accessToken)
                .retrieve()
                .body(GmailHistoryListResponse.class);
    }

    public GmailMessageListResponse messagesList(String accessToken, String query, String pageToken) {
        UriComponentsBuilder builder  = UriComponentsBuilder.fromUriString(GMAIL_API_BASE + "/messages")
                .queryParam("q", query);
        if(pageToken != null) {
            builder.queryParam("pageToken", pageToken);
        }

        URI uri = builder.encode().build().toUri();

        return restClient.get()
                .uri(uri)
                .header("Authorization", "Bearer " + accessToken)
                .retrieve()
                .body(GmailMessageListResponse.class);
    }

    public GmailMessageResponse getMessage(String accessToken, String messageId) {
        URI uri = UriComponentsBuilder.fromUriString(GMAIL_API_BASE + "/messages/" + messageId)
                .queryParam("format", "full")
                .encode()
                .build()
                .toUri();

        return restClient.get()
                .uri(uri)
                .header("Authorization", "Bearer " + accessToken)
                .retrieve()
                .body(GmailMessageResponse.class);
    }
}
