package com.phonepro.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.SpringApplication;
import org.springframework.context.ApplicationContext;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.security.DigestInputStream;
import java.security.MessageDigest;
import java.time.Duration;
import java.time.Instant;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Remote-update channel client (owner decision 2026-11-19).
 *
 * Talks to DeveloperCenter's product update channel:
 *   GET {DEVCENTER_URL}/api/v1/updates/phonepro/manifest  (Bearer PHONEPRO_UPDATE_TOKEN)
 *   GET {DEVCENTER_URL}/api/v1/updates/phonepro/file
 *
 * Apply flow: download the artifact into data/updates, verify its SHA-256
 * against the manifest, write pending.json, generate apply-update.ps1 from
 * the bundled template, spawn it detached, then exit. The script performs
 * the jar swap once this process is gone, relaunches through the normal
 * launcher chain, and rolls back to the backup jar if health never returns.
 * Nothing is ever applied without a matching hash.
 */
@Service
public class UpdateService {

    private static final Logger log = LoggerFactory.getLogger(UpdateService.class);

    private static final String PRODUCT_PATH = "phonepro";
    private static final String MANIFEST_PATH = "/api/v1/updates/" + PRODUCT_PATH + "/manifest";
    private static final String FILE_PATH = "/api/v1/updates/" + PRODUCT_PATH + "/file";
    private static final String SCRIPT_TEMPLATE = "update/apply-update.ps1";
    private static final String PORT_PLACEHOLDER = "__PORT__";

    private final ObjectMapper objectMapper;
    private final ApplicationContext applicationContext;
    private final String currentVersion;
    private final String primaryUrl;
    private final String fallbackUrl;
    private final String updateToken;
    private final Path dataDir;
    private final int serverPort;
    private final HttpClient http;

    public UpdateService(ObjectMapper objectMapper,
                         ApplicationContext applicationContext,
                         @Value("${app.version:0.0.0}") String currentVersion,
                         @Value("${DEVCENTER_URL:}") String primaryUrl,
                         @Value("${app.license.devcenter-local-url:}") String fallbackUrl,
                         @Value("${PHONEPRO_UPDATE_TOKEN:}") String updateToken,
                         @Value("${spring.datasource.url:}") String datasourceUrl,
                         @Value("${server.port:8095}") int serverPort) {
        this.objectMapper = objectMapper;
        this.applicationContext = applicationContext;
        this.currentVersion = currentVersion == null || currentVersion.isBlank() ? "0.0.0" : currentVersion.trim();
        this.primaryUrl = trimUrl(primaryUrl);
        this.fallbackUrl = trimUrl(fallbackUrl);
        this.updateToken = updateToken == null ? "" : updateToken.trim();
        this.dataDir = deriveDataDir(datasourceUrl);
        this.serverPort = serverPort;
        this.http = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(10))
                .followRedirects(HttpClient.Redirect.NORMAL)
                .build();
    }

    public String currentVersion() {
        return currentVersion;
    }

    public Path updatesDir() {
        return dataDir.resolve("updates");
    }

    public boolean isConfigured() {
        return primaryUrl != null && !updateToken.isEmpty();
    }

    // ------------------------------------------------------------------
    // Update check
    // ------------------------------------------------------------------

    public Map<String, Object> checkForUpdate() {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("currentVersion", currentVersion);
        result.put("latestVersion", null);
        result.put("updateAvailable", false);
        result.put("notes", "");
        if (!isConfigured()) {
            result.put("reason", "NOT_CONFIGURED");
            return result;
        }
        FetchResult fetch = fetchManifest();
        if (fetch.errorReason() != null) {
            result.put("reason", fetch.errorReason());
            return result;
        }
        Manifest manifest = fetch.manifest();
        result.put("latestVersion", manifest.version());
        result.put("notes", manifest.notes() == null ? "" : manifest.notes());
        result.put("updateAvailable", compareVersions(manifest.version(), currentVersion) > 0);
        result.put("reason", null);
        return result;
    }

    // ------------------------------------------------------------------
    // Stage + apply
    // ------------------------------------------------------------------

    /**
     * Downloads the latest artifact and verifies it against the manifest.
     * Returns {staged, targetVersion, stagedFile, sha256}. Throws
     * UpdateException (with a machine-readable code) on any failure; a
     * hash-mismatched download is deleted, never kept.
     */
    public Map<String, Object> stageUpdate() throws IOException {
        if (!isConfigured()) {
            throw new UpdateException("NOT_CONFIGURED", 503);
        }
        FetchResult fetch = fetchManifest();
        if (fetch.errorReason() != null) {
            throw new UpdateException(fetch.errorReason(), 502);
        }
        Manifest manifest = fetch.manifest();
        if (compareVersions(manifest.version(), currentVersion) <= 0) {
            throw new UpdateException("NO_UPDATE_AVAILABLE", 409);
        }

        Path dir = updatesDir();
        Files.createDirectories(dir);
        Path staged = dir.resolve("staged-" + manifest.version() + ".jar");

        String calculated = downloadArtifact(manifest, staged);
        if (!calculated.equalsIgnoreCase(manifest.sha256().trim())) {
            Files.deleteIfExists(staged);
            log.warn("[UPDATE] SHA-256 mismatch for {} - staged file deleted", manifest.version());
            throw new UpdateException("HASH_MISMATCH", 400);
        }
        if (manifest.sizeBytes() > 0 && Files.size(staged) != manifest.sizeBytes()) {
            Files.deleteIfExists(staged);
            throw new UpdateException("SIZE_MISMATCH", 400);
        }
        log.info("[UPDATE] staged {} (sha256 verified)", staged.getFileName());

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("staged", true);
        result.put("targetVersion", manifest.version());
        result.put("stagedFile", staged.getFileName().toString());
        result.put("sha256", calculated);
        return result;
    }

    /**
     * Stages the update, records pending.json, generates the applier script,
     * spawns it detached and schedules this process to exit. Returns
     * {staged:true, targetVersion} for the 202 response.
     */
    public Map<String, Object> applyUpdate() throws IOException {
        Map<String, Object> staged = stageUpdate();
        String targetVersion = (String) staged.get("targetVersion");
        Path dir = updatesDir();

        Map<String, Object> pending = new LinkedHashMap<>();
        pending.put("version", targetVersion);
        pending.put("previousVersion", currentVersion);
        pending.put("stagedFile", staged.get("stagedFile"));
        pending.put("sha256", staged.get("sha256"));
        pending.put("at", Instant.now().toString());
        Files.writeString(dir.resolve("pending.json"),
                objectMapper.writeValueAsString(pending), StandardCharsets.UTF_8);

        String template = new ClassPathResource(SCRIPT_TEMPLATE).getContentAsString(StandardCharsets.UTF_8);
        String script = template.replace(PORT_PLACEHOLDER, String.valueOf(serverPort));
        Path scriptPath = dir.resolve("apply-update.ps1");
        Files.writeString(scriptPath, script, StandardCharsets.UTF_8);

        triggerApplyAndExit(scriptPath);

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("staged", true);
        result.put("targetVersion", targetVersion);
        return result;
    }

    /** Spawns the applier detached (it must outlive this JVM), then exits gracefully. */
    protected void triggerApplyAndExit(Path scriptPath) {
        Path spawnLog = updatesDir().resolve("apply-spawn.log");
        try {
            new ProcessBuilder("powershell.exe", "-NoProfile", "-ExecutionPolicy", "Bypass",
                    "-File", scriptPath.toString())
                    .directory(updatesDir().toFile())
                    .redirectOutput(ProcessBuilder.Redirect.appendTo(spawnLog.toFile()))
                    .redirectError(ProcessBuilder.Redirect.appendTo(spawnLog.toFile()))
                    .start();
            log.info("[UPDATE] applier spawned from {}; exiting for the swap", scriptPath);
        } catch (IOException ex) {
            log.error("[UPDATE] failed to spawn applier: {}", ex.getMessage());
            throw new UpdateException("SPAWN_FAILED", 500);
        }
        Thread exitThread = new Thread(() -> {
            try {
                Thread.sleep(1500);
            } catch (InterruptedException ie) {
                Thread.currentThread().interrupt();
            }
            int code = SpringApplication.exit(applicationContext, () -> 0);
            System.exit(code);
        }, "phonepro-update-exit");
        exitThread.setDaemon(false);
        exitThread.start();
    }

    // ------------------------------------------------------------------
    // Status
    // ------------------------------------------------------------------

    public Map<String, Object> updateStatus() {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("version", currentVersion);
        Object lastResult = null;
        Path file = updatesDir().resolve("last-result.json");
        if (Files.isRegularFile(file)) {
            try {
                lastResult = objectMapper.readValue(Files.readString(file, StandardCharsets.UTF_8), Map.class);
            } catch (Exception ignored) {
                lastResult = null;
            }
        }
        result.put("lastResult", lastResult);
        return result;
    }

    // ------------------------------------------------------------------
    // DeveloperCenter transport
    // ------------------------------------------------------------------

    private record Manifest(String version, String fileName, String sha256, long sizeBytes, String notes) {
    }

    private record FetchResult(Manifest manifest, String errorReason) {
        static FetchResult ok(Manifest m) {
            return new FetchResult(m, null);
        }

        static FetchResult error(String reason) {
            return new FetchResult(null, reason);
        }
    }

    private FetchResult fetchManifest() {
        String[] bases = fallbackUrl != null && !fallbackUrl.equals(primaryUrl)
                ? new String[]{primaryUrl, fallbackUrl}
                : new String[]{primaryUrl};
        for (String base : bases) {
            if (base == null) {
                continue;
            }
            try {
                HttpRequest request = HttpRequest.newBuilder()
                        .uri(URI.create(base + MANIFEST_PATH))
                        .timeout(Duration.ofSeconds(20))
                        .header("Accept", "application/json")
                        .header("Authorization", "Bearer " + updateToken)
                        .header("User-Agent", "PhonePro/" + currentVersion)
                        .GET()
                        .build();
                HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
                int status = response.statusCode();
                if (status == 200) {
                    JsonNode node = objectMapper.readTree(response.body());
                    String version = node.path("version").asText(null);
                    String fileName = node.path("fileName").asText(null);
                    String sha256 = node.path("sha256").asText(null);
                    if (version == null || fileName == null || sha256 == null) {
                        return FetchResult.error("INVALID_MANIFEST");
                    }
                    return FetchResult.ok(new Manifest(version, fileName, sha256,
                            node.path("sizeBytes").asLong(0), node.path("notes").asText("")));
                }
                if (status == 404) {
                    return FetchResult.error("NO_RELEASE");
                }
                if (status == 401) {
                    return FetchResult.error("UNAUTHORIZED");
                }
                log.warn("[UPDATE] manifest check answered HTTP {} by {}", status, base);
                return FetchResult.error("DC_HTTP_" + status);
            } catch (Exception ex) {
                log.warn("[UPDATE] manifest check failed against {}: {}", base, ex.getMessage());
                // transport failure: fall through to the fallback base, if any
            }
        }
        return FetchResult.error("DC_UNREACHABLE");
    }

    private String downloadArtifact(Manifest manifest, Path target) throws IOException {
        String[] bases = fallbackUrl != null && !fallbackUrl.equals(primaryUrl)
                ? new String[]{primaryUrl, fallbackUrl}
                : new String[]{primaryUrl};
        Exception lastError = null;
        for (String base : bases) {
            if (base == null) {
                continue;
            }
            try {
                HttpRequest request = HttpRequest.newBuilder()
                        .uri(URI.create(base + FILE_PATH))
                        .timeout(Duration.ofMinutes(10))
                        .header("Authorization", "Bearer " + updateToken)
                        .header("User-Agent", "PhonePro/" + currentVersion)
                        .GET()
                        .build();
                HttpResponse<InputStream> response = http.send(request, HttpResponse.BodyHandlers.ofInputStream());
                if (response.statusCode() != 200) {
                    throw new UpdateException("DOWNLOAD_FAILED", 502);
                }
                MessageDigest digest = MessageDigest.getInstance("SHA-256");
                try (InputStream in = response.body();
                     DigestInputStream dis = new DigestInputStream(in, digest);
                     OutputStream out = Files.newOutputStream(target)) {
                    dis.transferTo(out);
                }
                return HexFormat.of().formatHex(digest.digest());
            } catch (UpdateException ex) {
                throw ex;
            } catch (Exception ex) {
                lastError = ex;
                log.warn("[UPDATE] download failed against {}: {}", base, ex.getMessage());
            }
        }
        throw new UpdateException("DOWNLOAD_FAILED", 502);
    }

    // ------------------------------------------------------------------
    // Helpers
    // ------------------------------------------------------------------

    /** Dotted-numeric version compare: positive when a &gt; b ("1.10.0" &gt; "1.9.9"). */
    public static int compareVersions(String a, String b) {
        String[] pa = segments(a);
        String[] pb = segments(b);
        int n = Math.max(pa.length, pb.length);
        for (int i = 0; i < n; i++) {
            int x = i < pa.length ? segmentValue(pa[i]) : 0;
            int y = i < pb.length ? segmentValue(pb[i]) : 0;
            if (x != y) {
                return Integer.compare(x, y);
            }
        }
        return 0;
    }

    private static String[] segments(String version) {
        if (version == null || version.isBlank()) {
            return new String[0];
        }
        return version.trim().split("\\.");
    }

    private static int segmentValue(String segment) {
        String digits = segment.replaceAll("^(\\d+).*$", "$1");
        if (digits.isEmpty() || !digits.chars().allMatch(Character::isDigit)) {
            return 0;
        }
        try {
            return Integer.parseInt(digits);
        } catch (NumberFormatException ex) {
            return 0;
        }
    }

    /** The install data dir, derived from the SQLite path the app itself resolved. */
    static Path deriveDataDir(String datasourceUrl) {
        try {
            if (datasourceUrl != null && datasourceUrl.startsWith("jdbc:sqlite:")) {
                String path = datasourceUrl.substring("jdbc:sqlite:".length());
                int q = path.indexOf('?');
                if (q >= 0) {
                    path = path.substring(0, q);
                }
                Path parent = Paths.get(path).getParent();
                if (parent != null) {
                    return parent;
                }
            }
        } catch (RuntimeException ignored) {
            // fall through to the relative default
        }
        return Paths.get("data");
    }

    private static String trimUrl(String url) {
        if (url == null || url.isBlank()) {
            return null;
        }
        String u = url.trim();
        return u.endsWith("/") ? u.substring(0, u.length() - 1) : u;
    }

    public static class UpdateException extends RuntimeException {
        private final String code;
        private final int httpStatus;

        public UpdateException(String code, int httpStatus) {
            super(code);
            this.code = code;
            this.httpStatus = httpStatus;
        }

        public String code() {
            return code;
        }

        public int httpStatus() {
            return httpStatus;
        }
    }
}
