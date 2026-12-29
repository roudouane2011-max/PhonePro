package com.phonepro.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;

/**
 * HTTP client for the EL GOLEA CLOUD storefront licence check.
 *
 * The personalised installer leaves the customer's local key
 * (ELG-PHONE-..., derived from his cloud licence) in
 * %LOCALAPPDATA%\ELGOLEA\phonepro\activation-key.txt. The same key stays
 * valid when the trial is converted to the annual licence in the store,
 * so PhonePro re-checks it here instead of asking for a reinstall:
 *
 *   POST {cloud}/api/storefront/licenses/verify-local-key
 *        body: { programId:'phonepro', localKey, deviceFingerprint?, deviceLabel? }
 *        resp: { valid, status, effectiveStatus, endsAt }
 *
 * Network failures return Optional.empty() (OFFLINE: the caller keeps the
 * current local licence untouched, never locks the shop out over a blip).
 * The key is never logged.
 */
@Component
public class ElGoleaCloudClient {

    private static final Logger log = LoggerFactory.getLogger(ElGoleaCloudClient.class);

    private final ObjectMapper objectMapper;
    private final HttpClient http;
    private final String cloudUrl;
    private final String appVersion;
    private final int timeoutSeconds;

    public ElGoleaCloudClient(
            ObjectMapper objectMapper,
            @Value("${app.license.cloud-url:https://elgoleadevl.com}") String cloudUrl,
            @Value("${app.license.app-version:1.3.9}") String appVersion,
            @Value("${app.license.http-timeout-seconds:6}") int timeoutSeconds) {
        this.objectMapper = objectMapper;
        this.cloudUrl = trimUrl(cloudUrl);
        this.appVersion = appVersion;
        this.timeoutSeconds = timeoutSeconds;
        this.http = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(timeoutSeconds))
                .followRedirects(HttpClient.Redirect.NORMAL)
                .build();
    }

    /** Cloud answer about one local key. status/effectiveStatus are raw. */
    public record CloudLicense(boolean valid, String status, String effectiveStatus, Instant endsAt) {
        /** The status that decides: effectiveStatus when present, else status. */
        public String effective() {
            String s = effectiveStatus != null && !effectiveStatus.isBlank() ? effectiveStatus : status;
            return s == null ? "" : s.trim().toLowerCase();
        }
    }

    public Optional<CloudLicense> verifyLocalKey(String localKey, String deviceFingerprint, String deviceLabel) {
        if (cloudUrl == null || localKey == null || localKey.isBlank()) {
            return Optional.empty();
        }
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("programId", "phonepro");
        body.put("localKey", localKey.trim());
        if (deviceFingerprint != null && !deviceFingerprint.isBlank()) {
            body.put("deviceFingerprint", deviceFingerprint);
        }
        if (deviceLabel != null && !deviceLabel.isBlank()) {
            body.put("deviceLabel", deviceLabel);
        }
        String url = cloudUrl + "/api/storefront/licenses/verify-local-key";
        long started = System.currentTimeMillis();
        try {
            String json = objectMapper.writeValueAsString(body);
            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create(url))
                    .timeout(Duration.ofSeconds(timeoutSeconds))
                    .header("Content-Type", "application/json")
                    .header("Accept", "application/json")
                    .header("User-Agent", "PhonePro/" + appVersion)
                    .POST(HttpRequest.BodyPublishers.ofString(json, StandardCharsets.UTF_8))
                    .build();
            HttpResponse<String> response =
                    http.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            int code = response.statusCode();
            log.info("[CLOUD-LICENSE] verify-local-key -> {} ({} ms)", code,
                    System.currentTimeMillis() - started);
            if (code < 200 || code >= 300 || response.body() == null || response.body().isBlank()) {
                // A non-2xx is not a licence verdict: treat like offline and
                // keep the local licence exactly as it is.
                return Optional.empty();
            }
            JsonNode root = objectMapper.readTree(response.body());
            JsonNode node = root != null && root.hasNonNull("data") && root.get("data").isObject()
                    ? root.get("data") : root;
            if (node == null || !node.isObject()) {
                return Optional.empty();
            }
            return Optional.of(new CloudLicense(
                    node.path("valid").asBoolean(false),
                    textOrNull(node, "status"),
                    textOrNull(node, "effectiveStatus"),
                    parseInstant(node.get("endsAt"))));
        } catch (Exception e) {
            log.info("[CLOUD-LICENSE] verify-local-key unreachable after {} ms (offline grace applies)",
                    System.currentTimeMillis() - started);
            return Optional.empty();
        }
    }

    private static String textOrNull(JsonNode node, String field) {
        JsonNode n = node.get(field);
        return n == null || n.isNull() ? null : n.asText();
    }

    /** Accepts ISO instant / offset date-time / plain date / epoch. */
    static Instant parseInstant(JsonNode node) {
        if (node == null || node.isNull()) return null;
        if (node.isNumber()) {
            long v = node.asLong();
            return v > 10_000_000_000L ? Instant.ofEpochMilli(v) : Instant.ofEpochSecond(v);
        }
        String s = node.asText("").trim();
        if (s.isBlank()) return null;
        try { return Instant.parse(s); } catch (Exception ignored) {}
        try { return OffsetDateTime.parse(s).toInstant(); } catch (Exception ignored) {}
        try { return LocalDate.parse(s).plusDays(1).atStartOfDay(ZoneOffset.UTC).toInstant(); }
        catch (Exception ignored) {}
        return null;
    }

    private static String trimUrl(String url) {
        if (url == null || url.isBlank()) return null;
        String u = url.trim();
        return u.endsWith("/") ? u.substring(0, u.length() - 1) : u;
    }
}
