package com.example.demo.service;

import com.example.demo.exception.GmailException;
import com.example.demo.exception.GmailNotConfiguredException;
import com.fasterxml.jackson.databind.JsonNode;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Gmail API con refresh token, en Spring.
 *
 * No usa SMTP. Canjea el refresh token por un access token y llama a
 * gmail.googleapis.com. La API key/refresh token se configuran por entorno.
 */
@Service
@RequiredArgsConstructor
public class GmailService {

    private static final String TOKEN_URL = "https://oauth2.googleapis.com/token";
    private static final String GMAIL_API = "https://gmail.googleapis.com/gmail/v1/users/me";

    @Value("${app.gmail.mode:simulated}")
    private String mode;

    @Value("${app.gmail.client-id:}")
    private String clientId;

    @Value("${app.gmail.client-secret:}")
    private String clientSecret;

    @Value("${app.gmail.refresh-token:}")
    private String refreshToken;

    @Value("${app.gmail.from:}")
    private String from;

    public String mode() {
        return mode == null ? "simulated" : mode.toLowerCase();
    }

    public boolean isGmailMode() {
        return "gmail".equals(mode());
    }

    public boolean isConfigured() {
        return !clientId.isBlank() && !clientSecret.isBlank() && !refreshToken.isBlank();
    }

    public Map<String, Object> profile() {
        requireConfigured();
        try {
            JsonNode response = RestClient.create()
                    .get()
                    .uri(GMAIL_API + "/profile")
                    .header("Authorization", "Bearer " + accessToken())
                    .retrieve()
                    .body(JsonNode.class);

            Map<String, Object> result = new HashMap<>();
            result.put("connected", true);
            result.put("emailAddress", response == null ? "" : response.path("emailAddress").asText(""));
            result.put("messagesTotal", response == null ? 0 : response.path("messagesTotal").asInt(0));
            result.put("threadsTotal", response == null ? 0 : response.path("threadsTotal").asInt(0));
            return result;
        } catch (RestClientResponseException ex) {
            throw new GmailException("No se pudo leer el perfil de Gmail (HTTP "
                    + ex.getStatusCode().value() + ").");
        }
    }

    public String send(String to, String subject, String body) {
        requireConfigured();
        try {
            String raw = buildRaw(to, subject, body);
            RestClient.create()
                    .post()
                    .uri(GMAIL_API + "/messages/send")
                    .header("Authorization", "Bearer " + accessToken())
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(Map.of("raw", raw))
                    .retrieve()
                    .toBodilessEntity();
            return "gmail";
        } catch (RestClientResponseException ex) {
            throw new GmailException("Gmail rechazó el envío (HTTP "
                    + ex.getStatusCode().value() + ").");
        }
    }

    public List<GmailMessage> fetchUnread(int limit) {
        requireConfigured();
        int max = Math.max(1, Math.min(limit, 20));
        String token = accessToken();
        try {
            JsonNode listing = RestClient.create()
                    .get()
                    .uri(uriBuilder -> uriBuilder
                            .scheme("https")
                            .host("gmail.googleapis.com")
                            .path("/gmail/v1/users/me/messages")
                            .queryParam("q", "in:inbox is:unread")
                            .queryParam("maxResults", max)
                            .build())
                    .header("Authorization", "Bearer " + token)
                    .retrieve()
                    .body(JsonNode.class);

            List<GmailMessage> messages = new ArrayList<>();
            if (listing == null) {
                return messages;
            }
            for (JsonNode item : listing.path("messages")) {
                String id = item.path("id").asText("");
                if (id.isBlank()) {
                    continue;
                }
                JsonNode detail = RestClient.create()
                        .get()
                        .uri(uriBuilder -> uriBuilder
                                .scheme("https")
                                .host("gmail.googleapis.com")
                                .path("/gmail/v1/users/me/messages/" + id)
                                .queryParam("format", "full")
                                .build())
                        .header("Authorization", "Bearer " + token)
                        .retrieve()
                        .body(JsonNode.class);
                if (detail == null) {
                    continue;
                }
                Map<String, String> headers = headers(detail.path("payload"));
                String sender = headers.getOrDefault("from", "");
                if (sender.contains("<")) {
                    sender = sender.substring(sender.indexOf('<') + 1).replace(">", "").trim();
                }
                String bodyText = extractText(detail.path("payload"));
                if (bodyText.isBlank()) {
                    bodyText = detail.path("snippet").asText("");
                }
                messages.add(new GmailMessage(
                        id,
                        sender,
                        headers.getOrDefault("subject", ""),
                        bodyText
                ));
            }
            return messages;
        } catch (RestClientResponseException ex) {
            throw new GmailException("No se pudo leer Gmail (HTTP "
                    + ex.getStatusCode().value() + ").");
        }
    }

    private String accessToken() {
        MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
        form.add("client_id", clientId);
        form.add("client_secret", clientSecret);
        form.add("refresh_token", refreshToken);
        form.add("grant_type", "refresh_token");

        try {
            JsonNode response = RestClient.create()
                    .post()
                    .uri(TOKEN_URL)
                    .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                    .body(form)
                    .retrieve()
                    .body(JsonNode.class);
            String token = response == null ? "" : response.path("access_token").asText("");
            if (token.isBlank()) {
                throw new GmailException("Gmail no devolvió access_token.");
            }
            return token;
        } catch (RestClientResponseException ex) {
            String detail = ex.getResponseBodyAsString();
            if (detail.contains("unauthorized_client")) {
                throw new GmailException(
                        "El refresh token pertenece a otro cliente OAuth. "
                                + "Genera uno nuevo con el Client ID de backend-qph/.env.");
            }
            if (detail.contains("invalid_grant")) {
                throw new GmailException(
                        "El refresh token está vencido o fue revocado. Vuelve a autorizar Gmail.");
            }
            if (detail.contains("invalid_client")) {
                throw new GmailException(
                        "El Client ID o Client Secret de Gmail no son válidos.");
            }
            throw new GmailException("No se pudo renovar el token de Gmail (HTTP "
                    + ex.getStatusCode().value() + ").");
        }
    }

    private void requireConfigured() {
        if (!isConfigured()) {
            throw new GmailNotConfiguredException(
                    "Gmail no está configurado: faltan GMAIL_CLIENT_ID, "
                            + "GMAIL_CLIENT_SECRET o GMAIL_REFRESH_TOKEN.");
        }
    }

    private String buildRaw(String to, String subject, String body) {
        String encodedSubject = "=?UTF-8?B?"
                + Base64.getEncoder().encodeToString(subject.getBytes(StandardCharsets.UTF_8))
                + "?=";
        String encodedBody = Base64.getEncoder()
                .encodeToString(body.getBytes(StandardCharsets.UTF_8));

        StringBuilder mime = new StringBuilder();
        if (from != null && !from.isBlank()) {
            mime.append("From: ").append(from).append("\r\n");
        }
        mime.append("To: ").append(to).append("\r\n");
        mime.append("Subject: ").append(encodedSubject).append("\r\n");
        mime.append("MIME-Version: 1.0\r\n");
        mime.append("Content-Type: text/plain; charset=UTF-8\r\n");
        mime.append("Content-Transfer-Encoding: base64\r\n\r\n");
        mime.append(encodedBody);

        return Base64.getUrlEncoder().withoutPadding()
                .encodeToString(mime.toString().getBytes(StandardCharsets.UTF_8));
    }

    private Map<String, String> headers(JsonNode payload) {
        Map<String, String> headers = new HashMap<>();
        for (JsonNode header : payload.path("headers")) {
            headers.put(
                    header.path("name").asText("").toLowerCase(),
                    header.path("value").asText("")
            );
        }
        return headers;
    }

    private String extractText(JsonNode payload) {
        String mime = payload.path("mimeType").asText("");
        if (mime.startsWith("text/")) {
            String decoded = decode(payload.path("body").path("data").asText(""));
            if (mime.startsWith("text/html")) {
                decoded = decoded.replaceAll("<[^>]+>", " ");
                decoded = decoded.replaceAll("\\s+", " ").trim();
            }
            return decoded;
        }
        for (JsonNode part : payload.path("parts")) {
            String partMime = part.path("mimeType").asText("");
            if (partMime.startsWith("text/plain")) {
                String text = decode(part.path("body").path("data").asText(""));
                if (!text.isBlank()) {
                    return text;
                }
            }
        }
        for (JsonNode part : payload.path("parts")) {
            String text = extractText(part);
            if (!text.isBlank()) {
                return text;
            }
        }
        return "";
    }

    private String decode(String data) {
        if (data == null || data.isBlank()) {
            return "";
        }
        String padded = data;
        while (padded.length() % 4 != 0) {
            padded += "=";
        }
        try {
            return new String(Base64.getUrlDecoder().decode(padded), StandardCharsets.UTF_8);
        } catch (IllegalArgumentException ex) {
            return "";
        }
    }

    public record GmailMessage(String gmailId, String sender, String subject, String body) {
    }
}
