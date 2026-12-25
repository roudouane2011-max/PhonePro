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
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;

/**
 * HTTP client for the DeveloperCenter licence service.
 *
 * Contract used by PhonePro (align path/field names in DeveloperCenter if they differ):
 *
 *   POST {base}/api/v1/licensing/client/register
 *        body: installationId, deviceId, storeName, ownerName, phone, email, address,
 *              appVersion, osVersion, productCode
 *        resp: 200 { "licenseToken": "<RS256 JWT>", "status": "TRIAL" }
 *
 *   POST {base}/api/v1/licensing/activate
 *        body: licenseKey, installationId, deviceId, productCode, appVersion
 *        resp: 200 { "licenseToken": "<RS256 JWT>" }
 *              400/404 { "message": "..." }  -> key rejected
 *
 *   POST {base}/api/v1/licensing/verify        (heartbeat / renewal)
 *        body: licenseToken, installationId, deviceId
 *        resp: 200 { "status": "ACTIVE|SUSPENDED", "licenseToken": "<optional renewed JWT>" }
 *
 * Network failures return Optional.empty() (treated as OFFLINE, never as success).
 */
@Component
public class DeveloperCenterClient {

    private static final Logger log = LoggerFactory.getLogger(DeveloperCenterClient.class);

    private final ObjectMapper objectMapper;
    private final HttpClient http;
    private final String primaryUrl;
    private final String fallbackUrl;
    private final String productCode;
    private final String appVersion;
    private final int timeoutSeconds;

    public DeveloperCenterClient(
            ObjectMapper objectMapper,
            @Value("${app.license.devcenter-url:}") String primaryUrl,
            @Value("${app.license.devcenter-local-url:}") String fallbackUrl,
            @Value("${app.license.product-code:PHONE_PRO}") String productCode,
            @Value("${app.license.app-version:1.0.0}") String appVersion,
            @Value("${app.license.http-timeout-seconds:6}") int timeoutSeconds) {

        this.objectMapper = objectMapper;
        this.primaryUrl = trimUrl(primaryUrl);
        this.fallbackUrl = trimUrl(fallbackUrl);
        this.productCode = productCode;
        this.appVersion = appVersion;
        this.timeoutSeconds = timeoutSeconds;
        this.http = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(timeoutSeconds))
                .followRedirects(HttpClient.Redirect.NORMAL)
                .build();
    }

    public record DcResponse(int status, JsonNode body) {
        public boolean ok() {
            return status >= 200 && status < 300;
        }
        public String licenseToken() {
            if (body == null) return null;
            JsonNode n = body.get("licenseToken");
            if (n == null || n.isNull()) n = body.get("token");
            if (n == null || n.isNull()) {
                JsonNode data = body.get("data");
                if (data != null && !data.isNull()) {
                    n = data.get("licenseToken");
                    if (n == null || n.isNull()) n = data.get("token");
                }
            }
            return n != null && !n.isNull() ? n.asText() : null;
        }
        public String message() {
            if (body == null) return null;
            JsonNode n = body.get("message");
            return n != null ? n.asText() : null;
        }
    }

    public Optional<DcResponse> registerTrial(Map<String, Object> registrationPayload) {
        Map<String, Object> body = new LinkedHashMap<>(registrationPayload);
        body.put("productCode", productCode);
        body.put("appVersion", appVersion);
        if (body.containsKey("storeName") && !body.containsKey("shopName")) {
            body.put("shopName", body.get("storeName"));
        }
        // Try standard registration endpoint first
        Optional<DcResponse> resp = post("/api/v1/registration/register", body);
        if (resp.isPresent() && resp.get().ok()) {
            return resp;
        }
        return post("/api/v1/licensing/client/register", body);
    }

    public Optional<DcResponse> checkForUpdates(String currentVersion, Integer currentVersionCode) {
        String path = "/api/v1/licensing/updates/check?productCode=" + productCode
                + "&platform=DESKTOP"
                + (currentVersion != null ? "&currentVersion=" + currentVersion : "")
                + (currentVersionCode != null ? "&currentVersionCode=" + currentVersionCode : "");
        return get(path);
    }

    private Optional<DcResponse> get(String path) {
        if (primaryUrl != null) {
            Optional<DcResponse> r = sendGet(primaryUrl + path);
            if (r.isPresent()) return r;
        }
        if (fallbackUrl != null && !fallbackUrl.equals(primaryUrl)) {
            return sendGet(fallbackUrl + path);
        }
        return Optional.empty();
    }

    private Optional<DcResponse> sendGet(String url) {
        try {
            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create(url))
                    .timeout(Duration.ofSeconds(timeoutSeconds))
                    .header("Accept", "application/json")
                    .header("User-Agent", "PhonePro/" + appVersion)
                    .GET()
                    .build();
            HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            JsonNode tree = null;
            if (response.body() != null && !response.body().isBlank()) {
                try { tree = objectMapper.readTree(response.body()); } catch (Exception ignored) {}
            }
            return Optional.of(new DcResponse(response.statusCode(), tree));
        } catch (Exception ex) {
            log.warn("[DEVCENTER] GET {} failed: {}", url, ex.getMessage());
            return Optional.empty();
        }
    }

    public Optional<DcResponse> activate(String licenseKey, String installationId, String deviceId) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("licenseKey", licenseKey);
        body.put("installationId", installationId);
        body.put("deviceId", deviceId);
        body.put("productCode", productCode);
        body.put("appVersion", appVersion);
        return post("/api/v1/licensing/activate", body);
    }

    public Optional<DcResponse> verify(String licenseToken, String installationId, String deviceId) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("licenseToken", licenseToken);
        body.put("installationId", installationId);
        body.put("deviceId", deviceId);
        body.put("productCode", productCode);
        return post("/api/v1/licensing/verify", body);
    }

    // ---- transport -------------------------------------------------------

    private Optional<DcResponse> post(String path, Map<String, Object> payload) {
        if (primaryUrl != null) {
            Optional<DcResponse> r = send(primaryUrl + path, payload);
            if (r.isPresent()) return r;
        }
        if (fallbackUrl != null && !fallbackUrl.equals(primaryUrl)) {
            log.info("[DEVCENTER] primary unreachable, trying local fallback {}", fallbackUrl);
            return send(fallbackUrl + path, payload);
        }
        return Optional.empty();
    }

    private Optional<DcResponse> send(String url, Map<String, Object> payload) {
        long started = System.currentTimeMillis();
        try {
            String json = objectMapper.writeValueAsString(payload);
            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create(url))
                    .timeout(Duration.ofSeconds(timeoutSeconds))
                    .header("Content-Type", "application/json")
                    .header("Accept", "application/json")
                    .header("User-Agent", "PhonePro/" + appVersion)
                    .POST(HttpRequest.BodyPublishers.ofString(json, StandardCharsets.UTF_8))
                    .build();

            HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            int code = response.statusCode();
            JsonNode node = null;
            if (response.body() != null && !response.body().isBlank()) {
                try {
                    node = objectMapper.readTree(response.body());
                } catch (Exception ignored) {
                    node = null;
                }
            }
            log.info("[DEVCENTER] POST {} -> {} ({} ms)", url, code, System.currentTimeMillis() - started);
            return Optional.of(new DcResponse(code, node));
        } catch (Exception e) {
            log.warn("[DEVCENTER] POST {} failed after {} ms: {}", url,
                    System.currentTimeMillis() - started, e.toString());
            return Optional.empty();
        }
    }

    private static String trimUrl(String url) {
        if (url == null || url.isBlank()) return null;
        String u = url.trim();
        return u.endsWith("/") ? u.substring(0, u.length() - 1) : u;
    }
}
