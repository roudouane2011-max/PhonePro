package com.phonepro.config;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.config.BeanFactoryPostProcessor;
import org.springframework.beans.factory.config.ConfigurableListableBeanFactory;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

import java.nio.file.Files;
import java.nio.file.Path;

/**
 * SQLite creates the database FILE but never its parent DIRECTORY.
 * Without this, the very first start on a fresh machine fails with
 * "path to 'D:/App/.../data/phonepro.db' does not exist".
 *
 * Runs before any bean is instantiated, so the folder exists before the
 * connection pool opens the first connection.
 */
@Component
public class SqliteDatabasePreparer implements BeanFactoryPostProcessor {

    private static final Logger log = LoggerFactory.getLogger(SqliteDatabasePreparer.class);
    private static final String PREFIX = "jdbc:sqlite:";

    @Override
    public void postProcessBeanFactory(ConfigurableListableBeanFactory beanFactory) {
        Environment env = beanFactory.getBean(Environment.class);
        String url = env.getProperty("spring.datasource.url", "");
        if (!url.startsWith(PREFIX)) {
            return;   // not SQLite -> nothing to do
        }

        String path = url.substring(PREFIX.length());
        int query = path.indexOf('?');
        if (query >= 0) path = path.substring(0, query);
        if (path.isBlank() || path.startsWith(":memory:")) return;

        try {
            Path dbFile = Path.of(path).toAbsolutePath();
            Path dir = dbFile.getParent();
            if (dir != null && !Files.exists(dir)) {
                Files.createDirectories(dir);
                log.info("[SQLITE] created database directory {}", dir);
            }
            log.info("[SQLITE] database file: {}", dbFile);
        } catch (Exception e) {
            log.error("[SQLITE] cannot prepare the database directory for {}: {}", path, e.getMessage());
        }
    }
}
