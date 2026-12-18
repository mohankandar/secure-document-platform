package com.securedoc.platform.domain.business;

import com.securedoc.platform.domain.finding.EntityType;
import com.securedoc.platform.domain.identity.TenantId;

import java.time.Instant;
import java.util.EnumSet;
import java.util.Objects;
import java.util.Set;

/**
 * Tenant-owned business policy for what to redact and when review is required.
 *
 * <p>Task 0044: {@code searchableRedactedPages} (on by default) adds an invisible OCR text layer to every redacted page
 * (option B); off gives today's image-only redacted pages. Task 0049: {@code pageBatches} splits large documents for
 * Text and Find.
 *
 * <p>Task 0062: the kinds come from the {@link RedactionCatalog}; {@code packs} are the regulation packs in force (they
 * say why kinds are on; {@code enabledEntityTypes} alone decides what is found, so a kind can be fine-tuned);
 * {@code keepLastFour} are the kinds whose last four digits stay visible. Task 0099: the locked items are always
 * enabled, whatever {@code lockedItemsOn} says. That flag is false only for an entity from before the catalog whose
 * policy was not saved since; it no longer keeps that entity's locked items off (a locked item is never delivered).
 *
 * <p>Task 0083: {@code secondCheck} (off by default) has a second AI read the finished file before it is kept.
 *
 * <p>Task 0065: {@code caseInstructions} (off by default) shows a box for the case's instructions on New case and the
 * case panel, kept with the case for the people who work on it. No search reads them.
 *
 * <p>Task 0064: {@code vision} says whether routed pages are read by the vision model, and the routing threshold.
 *
 * <p>Task 0119: {@code finalCheckReread} (on by default) has the final check read again, with OCR and the vision model,
 * the picture pages no person looked at in the case. The final check's text search of every page is not switchable.
 *
 * <p>Task 0223 (owner 5 Dec): {@code acceptDuplicateDocuments} (on by default, for every entity) takes a file received
 * before as a new arrival; off refuses it as "already received", as before 0223.
 *
 * <p>Task 0227 (owner 5 Dec, on by default): {@code acceptRepeatedDropNames} takes a watched-folder drop whose name and
 * files were taken in before as a new case, when that earlier drop was accepted and its folder moved away. It works only
 * with {@code acceptDuplicateDocuments} on (the same files are otherwise "already received").
 */
public record TenantRedactionPolicy(
        TenantId tenantId,
        Set<EntityType> enabledEntityTypes,
        double autoRedactThreshold,
        ReviewMode reviewMode,
        boolean maskSsnLastFour,
        Instant updatedAt,
        boolean searchableRedactedPages,
        PageBatchSettings pageBatches,
        Set<RegulationPack> packs,
        Set<EntityType> keepLastFour,
        boolean lockedItemsOn,
        VisionSettings vision,
        boolean secondCheck,
        boolean caseInstructions,
        boolean finalCheckReread,
        boolean acceptDuplicateDocuments,
        boolean acceptRepeatedDropNames
) {
    /** The policy as it was before task 0227: a drop folder name used before is taken in again (on, the owner's default). */
    public TenantRedactionPolicy(TenantId tenantId, Set<EntityType> enabledEntityTypes, double autoRedactThreshold,
                                 ReviewMode reviewMode, boolean maskSsnLastFour, Instant updatedAt,
                                 boolean searchableRedactedPages, PageBatchSettings pageBatches,
                                 Set<RegulationPack> packs, Set<EntityType> keepLastFour, boolean lockedItemsOn,
                                 VisionSettings vision, boolean secondCheck, boolean caseInstructions,
                                 boolean finalCheckReread, boolean acceptDuplicateDocuments) {
        this(tenantId, enabledEntityTypes, autoRedactThreshold, reviewMode, maskSsnLastFour, updatedAt,
                searchableRedactedPages, pageBatches, packs, keepLastFour, lockedItemsOn, vision, secondCheck,
                caseInstructions, finalCheckReread, acceptDuplicateDocuments, true);
    }

    /** The policy as it was before task 0223: a file received before is taken in as a new arrival (on). */
    public TenantRedactionPolicy(TenantId tenantId, Set<EntityType> enabledEntityTypes, double autoRedactThreshold,
                                 ReviewMode reviewMode, boolean maskSsnLastFour, Instant updatedAt,
                                 boolean searchableRedactedPages, PageBatchSettings pageBatches,
                                 Set<RegulationPack> packs, Set<EntityType> keepLastFour, boolean lockedItemsOn,
                                 VisionSettings vision, boolean secondCheck, boolean caseInstructions,
                                 boolean finalCheckReread) {
        this(tenantId, enabledEntityTypes, autoRedactThreshold, reviewMode, maskSsnLastFour, updatedAt,
                searchableRedactedPages, pageBatches, packs, keepLastFour, lockedItemsOn, vision, secondCheck,
                caseInstructions, finalCheckReread, true);
    }

    /** The policy as it was before task 0119: the final check reads picture pages again (on). */
    public TenantRedactionPolicy(TenantId tenantId, Set<EntityType> enabledEntityTypes, double autoRedactThreshold,
                                 ReviewMode reviewMode, boolean maskSsnLastFour, Instant updatedAt,
                                 boolean searchableRedactedPages, PageBatchSettings pageBatches,
                                 Set<RegulationPack> packs, Set<EntityType> keepLastFour, boolean lockedItemsOn,
                                 VisionSettings vision, boolean secondCheck, boolean caseInstructions) {
        this(tenantId, enabledEntityTypes, autoRedactThreshold, reviewMode, maskSsnLastFour, updatedAt,
                searchableRedactedPages, pageBatches, packs, keepLastFour, lockedItemsOn, vision, secondCheck,
                caseInstructions, true);
    }

    /** The policy as it was before task 0065: no case instructions. */
    public TenantRedactionPolicy(TenantId tenantId, Set<EntityType> enabledEntityTypes, double autoRedactThreshold,
                                 ReviewMode reviewMode, boolean maskSsnLastFour, Instant updatedAt,
                                 boolean searchableRedactedPages, PageBatchSettings pageBatches,
                                 Set<RegulationPack> packs, Set<EntityType> keepLastFour, boolean lockedItemsOn,
                                 VisionSettings vision, boolean secondCheck) {
        this(tenantId, enabledEntityTypes, autoRedactThreshold, reviewMode, maskSsnLastFour, updatedAt,
                searchableRedactedPages, pageBatches, packs, keepLastFour, lockedItemsOn, vision, secondCheck, false);
    }

    /** The policy as it was before task 0083: no second check. */
    public TenantRedactionPolicy(TenantId tenantId, Set<EntityType> enabledEntityTypes, double autoRedactThreshold,
                                 ReviewMode reviewMode, boolean maskSsnLastFour, Instant updatedAt,
                                 boolean searchableRedactedPages, PageBatchSettings pageBatches,
                                 Set<RegulationPack> packs, Set<EntityType> keepLastFour, boolean lockedItemsOn,
                                 VisionSettings vision) {
        this(tenantId, enabledEntityTypes, autoRedactThreshold, reviewMode, maskSsnLastFour, updatedAt,
                searchableRedactedPages, pageBatches, packs, keepLastFour, lockedItemsOn, vision, false);
    }

    /** The policy as it was before task 0064, with the default vision settings. */
    public TenantRedactionPolicy(TenantId tenantId, Set<EntityType> enabledEntityTypes, double autoRedactThreshold,
                                 ReviewMode reviewMode, boolean maskSsnLastFour, Instant updatedAt,
                                 boolean searchableRedactedPages, PageBatchSettings pageBatches,
                                 Set<RegulationPack> packs, Set<EntityType> keepLastFour, boolean lockedItemsOn) {
        this(tenantId, enabledEntityTypes, autoRedactThreshold, reviewMode, maskSsnLastFour, updatedAt,
                searchableRedactedPages, pageBatches, packs, keepLastFour, lockedItemsOn, VisionSettings.DEFAULTS);
    }

    /** A policy from before the catalog (task 0062): no packs, every value removed in full, no locked items. */
    public TenantRedactionPolicy(TenantId tenantId, Set<EntityType> enabledEntityTypes, double autoRedactThreshold,
                                 ReviewMode reviewMode, boolean maskSsnLastFour, Instant updatedAt,
                                 boolean searchableRedactedPages, PageBatchSettings pageBatches) {
        this(tenantId, enabledEntityTypes, autoRedactThreshold, reviewMode, maskSsnLastFour, updatedAt,
                searchableRedactedPages, pageBatches, Set.of(), Set.of(), false);
    }

    /** The policy as it was before task 0049, with the default page batches. */
    public TenantRedactionPolicy(TenantId tenantId, Set<EntityType> enabledEntityTypes, double autoRedactThreshold,
                                 ReviewMode reviewMode, boolean maskSsnLastFour, Instant updatedAt,
                                 boolean searchableRedactedPages) {
        this(tenantId, enabledEntityTypes, autoRedactThreshold, reviewMode, maskSsnLastFour, updatedAt,
                searchableRedactedPages, PageBatchSettings.DEFAULTS);
    }

    /** The policy as it was before task 0044, with searchable redacted pages at their default (on). */
    public TenantRedactionPolicy(TenantId tenantId, Set<EntityType> enabledEntityTypes, double autoRedactThreshold,
                                 ReviewMode reviewMode, boolean maskSsnLastFour, Instant updatedAt) {
        this(tenantId, enabledEntityTypes, autoRedactThreshold, reviewMode, maskSsnLastFour, updatedAt, true);
    }

    public TenantRedactionPolicy {
        Objects.requireNonNull(tenantId, "tenantId must not be null");
        Objects.requireNonNull(enabledEntityTypes, "enabledEntityTypes must not be null");
        Objects.requireNonNull(reviewMode, "reviewMode must not be null");
        Objects.requireNonNull(updatedAt, "updatedAt must not be null");
        Objects.requireNonNull(pageBatches, "pageBatches must not be null");
        Objects.requireNonNull(vision, "vision must not be null");
        Objects.requireNonNull(packs, "packs must not be null");
        Objects.requireNonNull(keepLastFour, "keepLastFour must not be null");
        if (autoRedactThreshold < 0.0 || autoRedactThreshold > 1.0) {
            throw new IllegalArgumentException("autoRedactThreshold must be between 0 and 1");
        }
        if (!RedactionCatalog.kinds().containsAll(enabledEntityTypes)) {
            throw new IllegalArgumentException("Policy contains entity types that are not in the redaction catalog");
        }
        if (!RedactionCatalog.lastFourAllowed().containsAll(keepLastFour)) {
            throw new IllegalArgumentException("The last four digits can't be kept for one of the kinds");
        }
        EnumSet<EntityType> enabled = EnumSet.noneOf(EntityType.class);
        enabled.addAll(enabledEntityTypes);
        enabled.addAll(RedactionCatalog.lockedKinds());
        enabledEntityTypes = Set.copyOf(enabled);
        packs = Set.copyOf(packs);
        keepLastFour = Set.copyOf(keepLastFour);
    }

    /** The policy of a new entity: the catalog's defaults, with the locked items. */
    public static TenantRedactionPolicy defaults(TenantId tenantId) {
        return new TenantRedactionPolicy(tenantId, RedactionCatalog.onByDefault(), 0.80, ReviewMode.UNCERTAIN_ONLY,
                true, Instant.now(), true, PageBatchSettings.DEFAULTS, Set.of(), Set.of(), true);
    }

    /** The default policy as it was before the catalog: the four kinds the AI was asked for, nothing locked. */
    public static TenantRedactionPolicy defaultsBeforeCatalog(TenantId tenantId) {
        EnumSet<EntityType> four = EnumSet.copyOf(RedactionCatalog.onByDefault());
        four.retainAll(RedactionCatalog.askedOfAi());
        return new TenantRedactionPolicy(tenantId, four, 0.80, ReviewMode.UNCERTAIN_ONLY,
                true, Instant.now());
    }

    /** How a found value of this kind is covered. A locked item is always removed in full. */
    public RedactionStyle styleOf(EntityType type) {
        return keepLastFour.contains(type) && !RedactionCatalog.isLocked(type)
                ? RedactionStyle.KEEP_LAST_FOUR : RedactionStyle.REMOVE_FULLY;
    }

    public boolean isEnabled(EntityType type) {
        return enabledEntityTypes.contains(type);
    }
}
