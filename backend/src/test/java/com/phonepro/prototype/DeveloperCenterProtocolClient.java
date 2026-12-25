package com.phonepro.prototype;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

/** Protocol experiment, not wired to PhonePro and not an authorization decision. */
public final class DeveloperCenterProtocolClient {
    public record Registration(String installationId, String deviceId, String storeName,
        String ownerName, String phone, String address, String email, String appVersion,
        String osVersion, String productCode) {}
    public record Activation(String licenseKey, String installationId, String deviceId,
        String appVersion, String osVersion, String productCode) {}
    public record Handshake(String hardwareGuid, String installationId, String deviceName,
        String appVersion, String osVersion, Instant clientTimestamp, String productCode) {}
    private final URI base;
    private final HttpClient client;
    private final ObjectMapper mapper;
    public DeveloperCenterProtocolClient(URI base, ObjectMapper mapper) {
        if (base == null || base.getHost() == null || base.getUserInfo() != null || base.getQuery() != null
            || base.getFragment() != null || (base.getPath() != null && !base.getPath().isEmpty() && !base.getPath().equals("/")))
            throw new IllegalArgumentException("Invalid server origin");
        String host = base.getHost();
        boolean loopback = host.equalsIgnoreCase("localhost") || host.equals("127.0.0.1") || host.equals("[::1]") || host.equals("::1");
        if (!"https".equalsIgnoreCase(base.getScheme()) && !("http".equalsIgnoreCase(base.getScheme()) && loopback))
            throw new IllegalArgumentException("HTTPS required except loopback test server");
        this.base = base; this.mapper = mapper;
        this.client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).followRedirects(HttpClient.Redirect.NEVER).build();
    }
    /** This response is unsigned and must never by itself grant access. */
    public JsonNode register(Registration request) throws Exception { return post("/api/v1/licensing/client/register", request); }
    /** Successful activation is not proof of access: follow with a verified handshake. */
    public JsonNode activate(Activation request) throws Exception { return post("/api/v1/licensing/activate", request); }
    /** Returns parsed but untrusted fields; call HandshakeVerifier before use. */
    public HandshakeVerifier.Response handshake(Handshake request) throws Exception {
        JsonNode root = post("/api/v1/licensing/handshake", request);
        JsonNode d = root.path("data");
        if (!d.isObject() || !d.path("remoteDisabled").isBoolean()) throw new IllegalStateException("Invalid handshake envelope");
        JsonNode features = d.get("unlockedFeatures");
        List<String> list = null;
        if (features != null && !features.isNull()) {
            if (!features.isArray()) throw new IllegalStateException("Invalid features");
            list = new ArrayList<>();
            for (JsonNode f : features) { if (!f.isTextual()) throw new IllegalStateException("Invalid feature"); list.add(f.textValue()); }
        }
        return new HandshakeVerifier.Response(text(d,"productCode"), text(d,"installationId"), text(d,"licenseStatus"),
            text(d,"accountStatus"), text(d,"expiryDate"), d.get("remoteDisabled").booleanValue(), text(d,"disableReason"),
            list, text(d,"issuedAt"), text(d,"validUntil"), text(d,"nonce"), text(d,"signatureAlgorithm"), text(d,"signature"));
    }
    private static String text(JsonNode d, String name) {
        JsonNode v = d.get(name); if (v == null || v.isNull()) return null;
        if (!v.isTextual()) throw new IllegalStateException("Invalid handshake field: " + name);
        return v.textValue();
    }
    private JsonNode post(String path, Object body) throws Exception {
        byte[] data = mapper.writeValueAsBytes(body);
        var req = HttpRequest.newBuilder(base.resolve(path)).timeout(Duration.ofSeconds(8))
            .header("Content-Type", "application/json").POST(HttpRequest.BodyPublishers.ofByteArray(data)).build();
        var response = client.send(req, HttpResponse.BodyHandlers.ofByteArray());
        if (response.statusCode() < 200 || response.statusCode() >= 300)
            throw new IllegalStateException("DeveloperCenter HTTP " + response.statusCode());
        if (response.body().length > 1048576) throw new IllegalStateException("Response too large");
        return mapper.readTree(response.body());
    }
}
