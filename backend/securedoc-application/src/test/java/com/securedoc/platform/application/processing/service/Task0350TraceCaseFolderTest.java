package com.securedoc.platform.application.processing.service;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** Task 0350: a test-set case's trace folder is its drop's name, from {@code test_source} ("<set>/<drop folder>"). */
class Task0350TraceCaseFolderTest {

    @Test
    void theDropFolderIsTheLastPartOfTheTestSource() {
        assertEquals("ts1w-43-timeshare-whitlock", StagedProcessingService.dropFolder("ts1w/ts1w-43-timeshare-whitlock"));
        assertEquals("drop-09", StagedProcessingService.dropFolder(" drop-09 "));
        assertEquals("v6e-11", StagedProcessingService.dropFolder("sets\\v6e\\v6e-11"));
        assertEquals("ts1w/", StagedProcessingService.dropFolder("ts1w/"), "nothing after the slash: the whole name");
    }
}
