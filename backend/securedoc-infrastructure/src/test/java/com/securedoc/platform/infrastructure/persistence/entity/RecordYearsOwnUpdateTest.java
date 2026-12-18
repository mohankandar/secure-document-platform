package com.securedoc.platform.infrastructure.persistence.entity;

import jakarta.persistence.Column;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The record years and the files' keep times are saved on two cards: a save of the keep times never writes the years,
 * so neither card can undo a change the other just made.
 */
class RecordYearsOwnUpdateTest {

    @Test
    void aSaveOfTheKeepTimesNeverWritesTheRecordYears() throws Exception {
        Column years = TenantLifecyclePolicyEntity.class.getDeclaredField("recordRetentionYears").getAnnotation(Column.class);
        assertFalse(years.updatable(), "the years have their own update");
        assertTrue(years.insertable(), "a new entity's row is made with its years");
    }
}
