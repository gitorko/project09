package com.demo.project09.support;

import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;

import java.util.UUID;

/** In-memory H2 (PostgreSQL mode) with the real Liquibase SQL applied. */
public final class TestDb {

    private TestDb() {
    }

    public static JdbcTemplate create() {
        DriverManagerDataSource ds = new DriverManagerDataSource(
                "jdbc:h2:mem:" + UUID.randomUUID() + ";MODE=PostgreSQL;DB_CLOSE_DELAY=-1", "sa", "");
        ResourceDatabasePopulator populator = new ResourceDatabasePopulator(
                new ClassPathResource("db/changelog/changes/001-initial-schema.sql"),
                new ClassPathResource("db/changelog/changes/002-rag-document.sql"),
                new ClassPathResource("db/changelog/changes/003-user-memory.sql"));
        populator.execute(ds);
        return new JdbcTemplate(ds);
    }
}
