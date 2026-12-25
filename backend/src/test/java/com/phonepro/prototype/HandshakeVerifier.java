package com.phonepro.prototype;

import java.nio.charset.StandardCharsets;
import java.security.PublicKey;
import java.security.Signature;
import java.time.Clock;
import java.time.Instant;
import java.time.Duration;
import java.util.Base64;
import java.util.List;
import java.util.Objects;

/** Prototype only: verifies signed HANDSHAKE-V1 bytes; not an authorization policy. */
public final class HandshakeVerifier {
    public record Response(String productCode, String installationId, String licenseStatus,
        String accountStatus, String expiryDate, boolean remoteDisabled, String disableReason,
        List<String> unlockedFeatures, String issuedAt, String validUntil, String nonce,
        String signatureAlgorithm, String signature) {}
    private final PublicKey key;
    private final Clock clock;
    public HandshakeVerifier(PublicKey key, Clock clock) {
        this.key = Objects.requireNonNull(key);
        this.clock = Objects.requireNonNull(clock);
    }
    private static String safe(String s) { return s == null ? "" : s; }
    public static String canonical(Response r, String hardwareGuid) {
        return "HANDSHAKE-V1" + "\nproductCode=" + safe(r.productCode())
            + "\ninstallationId=" + safe(r.installationId())
            + "\nhardwareGuid=" + safe(hardwareGuid)
            + "\nlicenseStatus=" + safe(r.licenseStatus())
            + "\naccountStatus=" + safe(r.accountStatus())
            + "\nexpiryDate=" + (r.expiryDate() == null ? "null" : r.expiryDate())
            + "\nremoteDisabled=" + r.remoteDisabled()
            + "\ndisableReason=" + safe(r.disableReason())
            + "\nfeatures=" + (r.unlockedFeatures() == null ? "" : String.join(",", r.unlockedFeatures()))
            + "\nissuedAt=" + safe(r.issuedAt())
            + "\nvalidUntil=" + safe(r.validUntil())
            + "\nnonce=" + safe(r.nonce());
    }
    /** Valid signature, exact device binding and signed validity window only; not permission to use the app. */
    public boolean verify(Response r, String expectedProduct, String expectedInstallation, String hardwareGuid) {
        try {
            if (r == null || expectedProduct == null || expectedProduct.isBlank()
                || expectedInstallation == null || expectedInstallation.isBlank()
                || hardwareGuid == null || hardwareGuid.isBlank()
                || !expectedProduct.equals(r.productCode())
                || !expectedInstallation.equals(r.installationId())
                || r.nonce() == null || r.nonce().isBlank()
                || r.signature() == null || r.signature().isBlank()
                || !"SHA256withRSA".equals(r.signatureAlgorithm())) return false;
            Instant issued = Instant.parse(r.issuedAt());
            Instant until = Instant.parse(r.validUntil());
            Instant now = clock.instant();
            if (issued.isAfter(now.plus(Duration.ofMinutes(5))) || !until.isAfter(now)
                || !until.isAfter(issued)
                || !now.isBefore(issued.plus(Duration.ofDays(14)))) return false;
            Signature sig = Signature.getInstance("SHA256withRSA");
            sig.initVerify(key);
            sig.update(canonical(r, hardwareGuid).getBytes(StandardCharsets.UTF_8));
            return sig.verify(Base64.getDecoder().decode(r.signature()));
        } catch (Exception invalid) { return false; }
    }
}
