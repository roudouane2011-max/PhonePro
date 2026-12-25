package com.phonepro.service;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.nio.file.Files;
import java.time.Year;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Phase 0 fix 5: document numbers are sequential per (prefix, year) and
 * unique under concurrency (they replace Math.random() suffixes that
 * collided under the unique constraints).
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE)
class DocumentNumberServiceTest {
    static String db;
    static { try { db = Files.createTempDirectory("phonepro-docnum-").resolve("test.db").toString().replace('\\', '/'); } catch (Exception ex) { throw new RuntimeException(ex); } }
    @DynamicPropertySource static void properties(DynamicPropertyRegistry r) {
        r.add("spring.datasource.url", () -> "jdbc:sqlite:" + db + "?journal_mode=WAL&busy_timeout=5000&foreign_keys=on");
        r.add("app.jwt.secret", () -> "test-only-secret-123456789012345678901234567890");
        r.add("app.security.encryption-key", () -> "test-only-encryption-key-12345678");
        r.add("app.security.emergency-pin-salt", () -> "test-only-salt-1234567890");
        r.add("app.license.signing-salt", () -> "test-only-salt-1234567890");
    }

    @Autowired DocumentNumberService numbers;
    @Autowired PlatformTransactionManager txManager;
    @Autowired org.springframework.jdbc.core.JdbcTemplate jdbc;

    TransactionTemplate tx() {
        return new TransactionTemplate(txManager);
    }

    static String year() {
        return String.valueOf(Year.now().getValue());
    }

    @Test void sequentialTicketNumbersIncreaseFromOne() {
        assertEquals("REP-" + year() + "-00001", tx().execute(s -> numbers.nextTicketNumber()));
        assertEquals("REP-" + year() + "-00002", tx().execute(s -> numbers.nextTicketNumber()));
        assertEquals("REP-" + year() + "-00003", tx().execute(s -> numbers.nextTicketNumber()));
    }

    @Test void missingRowIsCreatedLazily() {
        // UPP is not used by the other tests in this class: deleting its
        // migration-seeded row simulates the first call after a new year
        // starts, which must recreate the row (seeded from history = none
        // here) and continue sequentially.
        jdbc.update("DELETE FROM document_counters WHERE counter_key = ?", "UPP-" + year());
        assertEquals("UPP-" + year() + "-00001", tx().execute(s -> numbers.nextPurchaseNumber()));
        assertEquals("UPP-" + year() + "-00002", tx().execute(s -> numbers.nextPurchaseNumber()));
    }

    @Test void concurrentReceiptNumbersAreAllUnique() throws Exception {
        int threads = 8;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<String>> futures = new ArrayList<>();
        for (int i = 0; i < threads; i++) {
            futures.add(pool.submit(() -> {
                start.await();
                return tx().execute(s -> numbers.nextReceiptNumber());
            }));
        }
        start.countDown();
        Set<String> got = new HashSet<>();
        for (Future<String> f : futures) {
            got.add(f.get(30, TimeUnit.SECONDS));
        }
        pool.shutdownNow();
        Set<String> expected = IntStream.rangeClosed(1, threads)
                .mapToObj(i -> "REC-" + year() + "-" + String.format("%05d", i))
                .collect(Collectors.toSet());
        assertEquals(expected, got, "concurrent callers must receive exactly the numbers 1.." + threads + ", each once");
    }
}
