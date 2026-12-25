package com.phonepro.prototype;

import java.time.Clock;
import java.time.Instant;
import java.util.Objects;

/** Illustrative fail-closed policy; not wired to app, statuses require server integration testing. */
public final class HandshakeAuthorizationPolicy {
    private final HandshakeVerifier verifier;
    private final Clock clock;
    public HandshakeAuthorizationPolicy(HandshakeVerifier verifier, Clock clock) {
        this.verifier = Objects.requireNonNull(verifier); this.clock = Objects.requireNonNull(clock);
    }
    public boolean permits(HandshakeVerifier.Response response, String product, String installation, String hardware) {
        if (!verifier.verify(response, product, installation, hardware) || response.remoteDisabled()) return false;
        String plan = response.licenseStatus();
        String account = response.accountStatus();
        boolean trial = "TRIAL".equals(plan);
        boolean pro = "PRO_30_DAYS".equals(plan) || "PRO_180_DAYS".equals(plan)
            || "PRO_365_DAYS".equals(plan) || "PRO_LIFETIME".equals(plan);
        if (!(trial || pro)) return false;
        // Registration creates PENDING accounts. Only permit pending status for trial.
        if (!("ACTIVE".equals(account) || (trial && ("PENDING".equals(account) || "TRIAL".equals(account))))) return false;
        try {
            String expiry = response.expiryDate();
            if (expiry == null || "null".equals(expiry)) return "PRO_LIFETIME".equals(plan);
            return Instant.parse(expiry).isAfter(clock.instant());
        } catch (RuntimeException invalid) { return false; }
    }
}
