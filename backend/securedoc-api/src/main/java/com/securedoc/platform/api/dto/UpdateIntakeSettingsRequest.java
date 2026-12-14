package com.securedoc.platform.api.dto;

/**
 * Task 0223: the Business Admin's intake settings. {@code acceptDuplicateDocuments} is required (on or off). Task 0227:
 * {@code acceptRepeatedDropNames} (Accept a drop folder name used before); left out, the stored value stays.
 */
public record UpdateIntakeSettingsRequest(Boolean acceptDuplicateDocuments, Boolean acceptRepeatedDropNames) {}
