package com.securedoc.platform.domain.routing;

import com.securedoc.platform.domain.identity.IntegrationConnectionId;
import com.securedoc.platform.domain.identity.TenantId;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/** Business-owned mapping from a deterministic routing marker to an IT-managed destination. */
public final class RoutingRule {
    private final UUID id;
    private final TenantId tenantId;
    private String destinationLabel;
    private RoutingMarkerType markerType;
    private String markerValue;
    private RoutingScanRegion scanRegion;
    private IntegrationConnectionId destinationConnectionId;
    private boolean enabled;
    /** Task 0307 (R12): which cases this rule applies to; LIVE_ONLY unless set. */
    private RuleScope appliesTo;
    /** Task 0312 (R13): the rule's splits also go to the document store, with the case's documents; off unless set. */
    private boolean alsoToDocumentStore;
    private final Instant createdAt;
    private Instant updatedAt;

    private RoutingRule(UUID id, TenantId tenantId, String destinationLabel, RoutingMarkerType markerType,
                        String markerValue, RoutingScanRegion scanRegion, IntegrationConnectionId destinationConnectionId,
                        boolean enabled, RuleScope appliesTo, Instant createdAt, Instant updatedAt) {
        this.id = Objects.requireNonNull(id);
        this.tenantId = Objects.requireNonNull(tenantId);
        this.createdAt = Objects.requireNonNull(createdAt);
        apply(destinationLabel, markerType, markerValue, scanRegion, destinationConnectionId, enabled, appliesTo, updatedAt);
    }

    public static RoutingRule create(TenantId tenantId, String destinationLabel, RoutingMarkerType markerType,
                                     String markerValue, RoutingScanRegion scanRegion,
                                     IntegrationConnectionId destinationConnectionId, boolean enabled, Instant now) {
        return create(tenantId, destinationLabel, markerType, markerValue, scanRegion, destinationConnectionId,
                enabled, RuleScope.LIVE_ONLY, now);
    }

    public static RoutingRule create(TenantId tenantId, String destinationLabel, RoutingMarkerType markerType,
                                     String markerValue, RoutingScanRegion scanRegion,
                                     IntegrationConnectionId destinationConnectionId, boolean enabled,
                                     RuleScope appliesTo, Instant now) {
        return new RoutingRule(UUID.randomUUID(), tenantId, destinationLabel, markerType, markerValue,
                scanRegion, destinationConnectionId, enabled, appliesTo, now, now);
    }

    public static RoutingRule reconstitute(UUID id, TenantId tenantId, String destinationLabel,
                                            RoutingMarkerType markerType, String markerValue,
                                            RoutingScanRegion scanRegion, IntegrationConnectionId destinationConnectionId,
                                            boolean enabled, Instant createdAt, Instant updatedAt) {
        return reconstitute(id, tenantId, destinationLabel, markerType, markerValue, scanRegion,
                destinationConnectionId, enabled, RuleScope.LIVE_ONLY, createdAt, updatedAt);
    }

    public static RoutingRule reconstitute(UUID id, TenantId tenantId, String destinationLabel,
                                            RoutingMarkerType markerType, String markerValue,
                                            RoutingScanRegion scanRegion, IntegrationConnectionId destinationConnectionId,
                                            boolean enabled, RuleScope appliesTo, Instant createdAt, Instant updatedAt) {
        return new RoutingRule(id, tenantId, destinationLabel, markerType, markerValue, scanRegion,
                destinationConnectionId, enabled, appliesTo, createdAt, updatedAt);
    }

    /** Keeps the rule's current scope (an edit from a client that does not send one changes nothing there). */
    public void update(String destinationLabel, RoutingMarkerType markerType, String markerValue,
                       RoutingScanRegion scanRegion, IntegrationConnectionId destinationConnectionId,
                       boolean enabled, Instant now) {
        apply(destinationLabel, markerType, markerValue, scanRegion, destinationConnectionId, enabled, appliesTo, now);
    }

    public void update(String destinationLabel, RoutingMarkerType markerType, String markerValue,
                       RoutingScanRegion scanRegion, IntegrationConnectionId destinationConnectionId,
                       boolean enabled, RuleScope appliesTo, Instant now) {
        apply(destinationLabel, markerType, markerValue, scanRegion, destinationConnectionId, enabled, appliesTo, now);
    }

    /** Task 0307: does this rule apply to a case of this intake type? */
    public boolean appliesTo(com.securedoc.platform.domain.intake.IntakeType caseType) {
        return appliesTo.covers(caseType);
    }

    private void apply(String destinationLabel, RoutingMarkerType markerType, String markerValue,
                       RoutingScanRegion scanRegion, IntegrationConnectionId destinationConnectionId,
                       boolean enabled, RuleScope appliesTo, Instant now) {
        if (destinationLabel == null || destinationLabel.isBlank()) throw new IllegalArgumentException("Destination label is required");
        if (destinationLabel.trim().length() > 120) throw new IllegalArgumentException("Destination label must be <= 120 characters");
        if (markerValue == null || markerValue.isBlank()) throw new IllegalArgumentException("Routing marker value is required");
        if (markerValue.trim().length() > 200) throw new IllegalArgumentException("Routing marker value must be <= 200 characters");
        this.destinationLabel = destinationLabel.trim();
        this.markerType = Objects.requireNonNull(markerType, "Routing marker type is required");
        this.markerValue = markerValue.trim();
        this.scanRegion = Objects.requireNonNull(scanRegion, "Routing scan region is required");
        this.destinationConnectionId = Objects.requireNonNull(destinationConnectionId, "Destination connection is required");
        this.enabled = enabled;
        this.appliesTo = Objects.requireNonNull(appliesTo, "Rule scope is required");
        this.updatedAt = Objects.requireNonNull(now);
    }

    public UUID id() { return id; }
    public TenantId tenantId() { return tenantId; }
    public String destinationLabel() { return destinationLabel; }
    public RoutingMarkerType markerType() { return markerType; }
    public String markerValue() { return markerValue; }
    public RoutingScanRegion scanRegion() { return scanRegion; }
    public IntegrationConnectionId destinationConnectionId() { return destinationConnectionId; }
    public boolean enabled() { return enabled; }
    public RuleScope scope() { return appliesTo; }
    public boolean alsoToDocumentStore() { return alsoToDocumentStore; }

    /** Task 0312: sets "Also send to the document store" (stored rules, and a create or edit that sends it). */
    public RoutingRule alsoToDocumentStore(boolean on) {
        this.alsoToDocumentStore = on;
        return this;
    }
    public Instant createdAt() { return createdAt; }
    public Instant updatedAt() { return updatedAt; }
}
