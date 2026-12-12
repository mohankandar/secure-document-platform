package com.securedoc.install;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

import java.io.OutputStream;
import java.io.PrintStream;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Task 0318 on a real PostgreSQL after the schema step: changelog 120's {@code findings.evidence} is there, nullable,
 * 400 characters, with its remark. Throwaway server only (LEXAVAULT_TEST_PG_URL).
 */
@EnabledIfEnvironmentVariable(named = ThrowawayDatabase.URL_VARIABLE, matches = "jdbc:postgresql:.*")
class Task0318EvidencePostgresTest {

    private static ThrowawayDatabase db;
    private static final String RUNTIME_USER = "lv_ev_" + UUID.randomUUID().toString().substring(0, 8);
    private static final String PASSWORD = UUID.randomUUID().toString();

    @BeforeAll
    static void create() throws Exception {
        db = ThrowawayDatabase.create("evidence");
        db.onServer("create role " + RUNTIME_USER + " login password '" + PASSWORD + "'");
        PrintStream quiet = new PrintStream(OutputStream.nullOutputStream());
        assertEquals(0, new SchemaStep(quiet, quiet).run(new String[] {"apply", "--runtime-user", RUNTIME_USER},
                db.env(SchemaStep.ENV_PREFIX)));
    }

    @AfterAll
    static void drop() throws Exception {
        if (db != null) {
            db.close();
            db.onServer("drop role if exists " + RUNTIME_USER);
        }
    }

    @Test
    void theColumnIsThereNullableWithItsRemark() {
        JdbcTemplate owner = new JdbcTemplate(new DriverManagerDataSource(db.url, db.user, db.password));
        assertEquals("YES|400", owner.queryForObject("select is_nullable || '|' || character_maximum_length"
                + " from information_schema.columns where table_name = 'findings' and column_name = 'evidence'", String.class));
        String remark = owner.queryForObject("select col_description('findings'::regclass, (select ordinal_position"
                + " from information_schema.columns where table_name = 'findings' and column_name = 'evidence')::int)",
                String.class);
        assertEquals(true, remark != null && remark.contains("never a value"));
        JdbcTemplate app = new JdbcTemplate(new DriverManagerDataSource(db.url, RUNTIME_USER, PASSWORD));
        assertEquals(0, app.queryForObject("select count(*) from findings where evidence is not null", Integer.class),
                "the app's account reads it");
    }
}
