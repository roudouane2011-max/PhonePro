package com.phonepro.config;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.InitializingBean;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.stereotype.Component;

import javax.sql.DataSource;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.math.BigInteger;
import java.util.HashSet;
import java.util.Set;
import java.util.regex.Pattern;
import java.security.MessageDigest;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Tiny replacement for Flyway on SQLite.
 *
 * Flyway has no official SQLite support, so PhonePro applies its own migrations:
 *   src/main/resources/db/migration-sqlite/V1__schema.sql
 *   src/main/resources/db/migration-sqlite/V2__seed.sql
 *   ... (add V3__something.sql later)
 *
 * How it works
 *   - keeps a "schema_migrations" table (file name + sha-256 + applied_at)
 *   - runs every file that was not applied yet, in file-name order, one transaction each
 *   - refuses to start if an ALREADY APPLIED file was edited afterwards (checksum mismatch),
 *     because that silently diverges databases between shops
 *
 * Adding a change later:
 *   1. create V3__add_something.sql   (never edit V1/V2 once shipped)
 *   2. restart the application
 */
@Component
public class SqliteMigrationRunner implements InitializingBean {

    private static final Logger log = LoggerFactory.getLogger(SqliteMigrationRunner.class);
    private static final String LOCATION = "classpath:db/migration-sqlite/*.sql";
    private static final Pattern FILE_NAME = Pattern.compile("^V([0-9]+)__[A-Za-z0-9_-]+\\.sql$");

    private final DataSource dataSource;

    public SqliteMigrationRunner(DataSource dataSource) {
        this.dataSource = dataSource;
    }

    @Override
    public void afterPropertiesSet() throws Exception {
        Map<String, Resource> files = loadMigrationFiles();
        if (files.isEmpty()) {
            throw new IllegalStateException("No SQLite migration files found at " + LOCATION);
        }

        try (Connection connection = dataSource.getConnection()) {
            connection.setAutoCommit(true);
            ensureMigrationTable(connection);

            Map<String, String> applied = loadApplied(connection);
            if (applied.isEmpty() && hasExistingApplicationTables(connection)) {
                throw new IllegalStateException("Existing SQLite tables found without migration history. " +
                        "Refusing to initialize: back up and migrate the database explicitly.");
            }
            for (String existing : applied.keySet()) {
                if (!files.containsKey(existing)) {
                    throw new IllegalStateException("Applied migration missing from application: " + existing);
                }
            }
            BigInteger highestApplied = applied.keySet().stream().map(this::version)
                    .max(BigInteger::compareTo).orElse(BigInteger.valueOf(-1));
            int executed = 0;

            for (Map.Entry<String, Resource> entry : files.entrySet()) {
                String fileName = entry.getKey();
                String sql = entry.getValue().getContentAsString(StandardCharsets.UTF_8);
                String checksum = sha256(sql);

                String previous = applied.get(fileName);
                if (previous != null) {
                    if (!previous.equals(checksum)) {
                        throw new IllegalStateException(
                                "Migration " + fileName + " was modified after it had been applied. " +
                                "Create a NEW Vxx__*.sql file instead of editing an applied one.");
                    }
                    continue;
                }

                if (version(fileName).compareTo(highestApplied) <= 0) {
                    throw new IllegalStateException("New migration is older than already applied migrations: " + fileName);
                }
                log.info("[SQLITE] applying {}", fileName);
                executeScript(connection, sql, fileName, checksum);
                executed++;
            }

            if (executed == 0) {
                log.info("[SQLITE] schema is up to date ({} migration(s) on record)", applied.size());
            } else {
                log.info("[SQLITE] {} migration(s) applied", executed);
            }
        }
    }

    // ------------------------------------------------------------------

    private BigInteger version(String fileName) {
        var matcher = FILE_NAME.matcher(fileName);
        if (!matcher.matches()) throw new IllegalStateException("Invalid migration file name: " + fileName);
        return new BigInteger(matcher.group(1));
    }

    private Map<String, Resource> loadMigrationFiles() throws IOException {
        var resolver = new PathMatchingResourcePatternResolver(getClass().getClassLoader());
        Resource[] resources = resolver.getResources(LOCATION);
        Set<BigInteger> versions = new HashSet<>();
        for (Resource resource : resources) {
            String name = resource.getFilename();
            if (!resource.exists() || name == null) throw new IllegalStateException("Invalid migration resource");
            if (!versions.add(version(name))) throw new IllegalStateException("Duplicate migration version: " + name);
        }
        Arrays.sort(resources, (a, b) -> version(a.getFilename()).compareTo(version(b.getFilename())));
        Map<String, Resource> ordered = new LinkedHashMap<>();
        for (Resource resource : resources) ordered.put(resource.getFilename(), resource);
        return ordered;
    }

    private void ensureMigrationTable(Connection c) throws SQLException {
        try (Statement s = c.createStatement()) {
            s.execute("""
                    CREATE TABLE IF NOT EXISTS schema_migrations (
                        file_name  TEXT PRIMARY KEY,
                        checksum   TEXT NOT NULL,
                        applied_at TEXT NOT NULL
                    )""");
        }
    }

    private Map<String, String> loadApplied(Connection c) throws SQLException {
        Map<String, String> applied = new LinkedHashMap<>();
        try (Statement s = c.createStatement();
             ResultSet rs = s.executeQuery("SELECT file_name, checksum FROM schema_migrations")) {
            while (rs.next()) {
                applied.put(rs.getString(1), rs.getString(2));
            }
        }
        return applied;
    }

    private boolean hasExistingApplicationTables(Connection c) throws SQLException {
        try (Statement s = c.createStatement(); ResultSet rs = s.executeQuery(
                "SELECT 1 FROM sqlite_master WHERE type='table' AND name NOT LIKE 'sqlite_%' " +
                "AND name <> 'schema_migrations' LIMIT 1")) {
            return rs.next();
        }
    }

    private void recordApplied(Connection c, String fileName, String checksum) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement(
                "INSERT INTO schema_migrations (file_name, checksum, applied_at) VALUES (?,?,datetime('now'))")) {
            ps.setString(1, fileName);
            ps.setString(2, checksum);
            ps.executeUpdate();
        }
    }

    /** Executes a script inside one transaction. */
    private void executeScript(Connection c, String sql, String fileName, String checksum) throws SQLException {
        boolean autoCommit = c.getAutoCommit();
        c.setAutoCommit(false);
        try (Statement s = c.createStatement()) {
            for (String statement : splitStatements(sql)) {
                s.execute(statement);
            }
            recordApplied(c, fileName, checksum);
            c.commit();
        } catch (SQLException e) {
            c.rollback();
            throw e;
        } finally {
            c.setAutoCommit(autoCommit);
        }
    }

    /**
     * Splits a SQL script on ';' while respecting:
     *   - single quoted strings  ('...' with '' as an escaped quote)
     *   - line comments          (-- ...)
     *   - block comments         (/* ... *\/)
     */
    static List<String> splitStatements(String sql) {
        final char quote = (char) 39;      // '
        List<String> statements = new ArrayList<>();
        StringBuilder current = new StringBuilder();
        boolean inString = false;

        for (int i = 0; i < sql.length(); i++) {
            char ch = sql.charAt(i);
            char next = (i + 1 < sql.length()) ? sql.charAt(i + 1) : (char) 0;

            if (!inString && ch == '-' && next == '-') {           // line comment
                while (i < sql.length() && sql.charAt(i) != (char) 10) i++;
                current.append((char) 10);
                continue;
            }
            if (!inString && ch == '/' && next == '*') {           // block comment
                i += 2;
                while (i + 1 < sql.length() && !(sql.charAt(i) == '*' && sql.charAt(i + 1) == '/')) i++;
                i++;
                continue;
            }
            if (ch == quote) {
                if (inString && next == quote) {                   // doubled quote = escaped
                    current.append(quote).append(quote);
                    i++;
                    continue;
                }
                inString = !inString;
                current.append(ch);
                continue;
            }
            if (ch == ';' && !inString) {
                String statement = current.toString().trim();
                if (!statement.isEmpty()) statements.add(statement);
                current.setLength(0);
                continue;
            }
            current.append(ch);
        }

        String tail = current.toString().trim();
        if (!tail.isEmpty()) statements.add(tail);
        return statements;
    }

    private static String sha256(String value) {
        try {
            return HexFormat.of().formatHex(
                    MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception e) {
            return Integer.toHexString(value.hashCode());
        }
    }
}
