package com.phonepro.config;

import com.phonepro.service.LicensingService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;

/**
 * PHASE 0 - online licence heartbeat.
 *
 * Every hour (app.license.handshake-interval-minutes) the stored licence token is
 * sent to DeveloperCenter. A renewed token replaces the old one, and a suspended
 * licence is detected. If DeveloperCenter is unreachable the current token keeps
 * working until its own expiry (offline grace), so a shop without internet is
 * never locked out by a network blip.
 */
@Configuration
@EnableScheduling
public class LicenceScheduler {

    private static final Logger log = LoggerFactory.getLogger(LicenceScheduler.class);

    private final LicensingService licensingService;

    public LicenceScheduler(LicensingService licensingService) {
        this.licensingService = licensingService;
    }

    @Scheduled(initialDelay = 60_000, fixedDelay = 900_000)   // first run after 1 min, then every 15 min
    public void heartbeat() {
        try {
            licensingService.refreshAllStores();
        } catch (Exception e) {
            log.warn("[LICENSE] Heartbeat cycle failed: {}", e.getMessage());
        }
    }
}
