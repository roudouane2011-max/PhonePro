package com.phonepro.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.context.ApplicationContext;

import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;

/**
 * Update channel client tests. A JDK HttpServer on loopback plays the
 * DeveloperCenter role, so manifest parsing, version comparison, download
 * and SHA-256 verification all run against real HTTP, with no production
 * contact and a temp data dir throughout.
 */
class UpdateServiceTest {

    private static final String TOKEN = "test-update-token";
    private static final byte[] JAR_BYTES = "phonepro-fake-artifact".getBytes(StandardCharsets.UTF_8);

    @TempDir
    Path dataDir;

    private HttpServer dc;
    private String baseUrl;
    private volatile int manifestStatus;
    private volatile String manifestBody;
    private volatile byte[] fileBytes;

    @BeforeEach
    void setUp() throws Exception {
        manifestStatus = 200;
        fileBytes = JAR_BYTES;
        manifestBody = manifestJson("1.3.2", sha256Hex(JAR_BYTES), JAR_BYTES.length);
        dc = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        dc.createContext("/api/v1/updates/phonepro/manifest", exchange -> {
            byte[] body = manifestBody.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", "application/json");
            exchange.sendResponseHeaders(manifestStatus, body.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(body);
            }
        });
        dc.createContext("/api/v1/updates/phonepro/file", exchange -> {
            exchange.getResponseHeaders().set("Content-Type", "application/java-archive");
            exchange.sendResponseHeaders(200, fileBytes.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(fileBytes);
            }
        });
        dc.start();
        baseUrl = "http://127.0.0.1:" + dc.getAddress().getPort();
    }

    @AfterEach
    void tearDown() {
        dc.stop(0);
    }

    private String manifestJson(String version, String sha256, long sizeBytes) {
        return "{\"product\":\"PHONEPRO\",\"version\":\"" + version + "\","
                + "\"fileName\":\"phonepro-backend.jar\",\"sha256\":\"" + sha256 + "\","
                + "\"sizeBytes\":" + sizeBytes + ",\"notes\":\"test notes\","
                + "\"publishedAt\":\"2026-11-19T10:00:00Z\"}";
    }

    private static String sha256Hex(byte[] bytes) throws Exception {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
    }

    private UpdateService newService(String currentVersion, String url, String token) {
        String dsUrl = "jdbc:sqlite:" + dataDir.resolve("phonepro.db") + "?journal_mode=WAL";
        return new UpdateService(new ObjectMapper(), mock(ApplicationContext.class),
                currentVersion, url, "", token, dsUrl, 8095);
    }

    // ------------------------------------------------------------------
    // Version comparison
    // ------------------------------------------------------------------

    @Test
    void versionComparisonIsDottedNumeric() {
        assertTrue(UpdateService.compareVersions("1.3.2", "1.3.1") > 0);
        assertTrue(UpdateService.compareVersions("1.3.1", "1.3.2") < 0);
        assertEquals(0, UpdateService.compareVersions("1.3.1", "1.3.1"));
        assertTrue(UpdateService.compareVersions("1.10.0", "1.9.9") > 0);
        assertTrue(UpdateService.compareVersions("2.0", "1.99.99") > 0);
        assertEquals(0, UpdateService.compareVersions("1.3", "1.3.0"));
    }

    // ------------------------------------------------------------------
    // Update check
    // ------------------------------------------------------------------

    @Test
    void checkReportsAvailableUpdate() {
        Map<String, Object> res = newService("1.3.1", baseUrl, TOKEN).checkForUpdate();
        assertEquals("1.3.1", res.get("currentVersion"));
        assertEquals("1.3.2", res.get("latestVersion"));
        assertEquals(Boolean.TRUE, res.get("updateAvailable"));
        assertEquals("test notes", res.get("notes"));
        assertNull(res.get("reason"));
    }

    @Test
    void checkReportsUpToDate() {
        Map<String, Object> res = newService("1.3.2", baseUrl, TOKEN).checkForUpdate();
        assertEquals(Boolean.FALSE, res.get("updateAvailable"));
        assertEquals("1.3.2", res.get("latestVersion"));
    }

    @Test
    void checkHandlesNoReleaseWithoutThrowing() {
        manifestStatus = 404;
        manifestBody = "{\"error\":\"NO_RELEASE\"}";
        Map<String, Object> res = newService("1.3.1", baseUrl, TOKEN).checkForUpdate();
        assertEquals(Boolean.FALSE, res.get("updateAvailable"));
        assertEquals("NO_RELEASE", res.get("reason"));
    }

    @Test
    void checkHandlesUnreachableDcWithoutThrowing() {
        Map<String, Object> res = newService("1.3.1", "http://127.0.0.1:1", TOKEN).checkForUpdate();
        assertEquals(Boolean.FALSE, res.get("updateAvailable"));
        assertEquals("DC_UNREACHABLE", res.get("reason"));
    }

    @Test
    void checkHandlesMissingConfiguration() {
        Map<String, Object> res = newService("1.3.1", baseUrl, "").checkForUpdate();
        assertEquals(Boolean.FALSE, res.get("updateAvailable"));
        assertEquals("NOT_CONFIGURED", res.get("reason"));
    }

    // ------------------------------------------------------------------
    // Staging + hash verification
    // ------------------------------------------------------------------

    @Test
    void stageDownloadsAndVerifiesArtifact() throws Exception {
        UpdateService service = newService("1.3.1", baseUrl, TOKEN);
        Map<String, Object> res = service.stageUpdate();
        assertEquals(Boolean.TRUE, res.get("staged"));
        assertEquals("1.3.2", res.get("targetVersion"));
        Path staged = service.updatesDir().resolve("staged-1.3.2.jar");
        assertTrue(Files.isRegularFile(staged));
        assertArrayEqualsLocal(JAR_BYTES, Files.readAllBytes(staged));
    }

    @Test
    void stageRejectsHashMismatchAndDeletes() {
        manifestBody = manifestJson("1.3.2", "0000000000000000000000000000000000000000000000000000000000000000", JAR_BYTES.length);
        UpdateService service = newService("1.3.1", baseUrl, TOKEN);
        UpdateService.UpdateException ex =
                assertThrows(UpdateService.UpdateException.class, service::stageUpdate);
        assertEquals("HASH_MISMATCH", ex.code());
        assertFalse(Files.exists(service.updatesDir().resolve("staged-1.3.2.jar")));
    }

    @Test
    void stageRejectsWhenNoNewerVersion() {
        UpdateService service = newService("1.3.2", baseUrl, TOKEN);
        UpdateService.UpdateException ex =
                assertThrows(UpdateService.UpdateException.class, service::stageUpdate);
        assertEquals("NO_UPDATE_AVAILABLE", ex.code());
    }

    // ------------------------------------------------------------------
    // Apply: pending record + generated script (exit hook neutralized)
    // ------------------------------------------------------------------

    @Test
    void applyWritesPendingAndGeneratesScript() throws Exception {
        AtomicReference<Path> spawnedScript = new AtomicReference<>();
        String dsUrl = "jdbc:sqlite:" + dataDir.resolve("phonepro.db") + "?journal_mode=WAL";
        UpdateService service = new UpdateService(new ObjectMapper(), mock(ApplicationContext.class),
                "1.3.1", baseUrl, "", TOKEN, dsUrl, 8095) {
            @Override
            protected void triggerApplyAndExit(Path scriptPath) {
                spawnedScript.set(scriptPath);
            }
        };

        Map<String, Object> res = service.applyUpdate();
        assertEquals(Boolean.TRUE, res.get("staged"));
        assertEquals("1.3.2", res.get("targetVersion"));

        Path dir = service.updatesDir();
        assertTrue(Files.isRegularFile(dir.resolve("pending.json")));
        String pending = Files.readString(dir.resolve("pending.json"), StandardCharsets.UTF_8);
        assertTrue(pending.contains("\"version\":\"1.3.2\""), pending);
        assertTrue(pending.contains("\"previousVersion\":\"1.3.1\""), pending);

        assertEquals(dir.resolve("apply-update.ps1"), spawnedScript.get());
        String script = Files.readString(spawnedScript.get(), StandardCharsets.UTF_8);
        assertTrue(script.contains("$port = '8095'"), "port placeholder must be substituted");
        assertFalse(script.contains("__PORT__"));
    }

    // ------------------------------------------------------------------
    // Status
    // ------------------------------------------------------------------

    @Test
    void statusParsesLastResult() throws Exception {
        UpdateService service = newService("1.3.2", baseUrl, TOKEN);
        Files.createDirectories(service.updatesDir());
        Files.writeString(service.updatesDir().resolve("last-result.json"),
                "{\"status\":\"APPLIED\",\"version\":\"1.3.2\",\"at\":\"2026-11-19T10:00:00Z\"}",
                StandardCharsets.UTF_8);
        Map<String, Object> res = service.updateStatus();
        assertEquals("1.3.2", res.get("version"));
        @SuppressWarnings("unchecked")
        Map<String, Object> last = (Map<String, Object>) res.get("lastResult");
        assertEquals("APPLIED", last.get("status"));
        assertEquals("1.3.2", last.get("version"));
    }

    @Test
    void statusWithoutLastResultIsNull() {
        Map<String, Object> res = newService("1.3.1", baseUrl, TOKEN).updateStatus();
        assertEquals("1.3.1", res.get("version"));
        assertNull(res.get("lastResult"));
    }

    private static void assertArrayEqualsLocal(byte[] expected, byte[] actual) {
        assertEquals(expected.length, actual.length);
        for (int i = 0; i < expected.length; i++) {
            assertEquals(expected[i], actual[i], "byte " + i);
        }
    }
}
