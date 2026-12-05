package com.securedoc.platform.api.dto;

/** Task 0223: the Business Admin's intake settings. {@code acceptDuplicateDocuments} is required (on or off). */
public record UpdateIntakeSettingsRequest(Boolean acceptDuplicateDocuments) {}
