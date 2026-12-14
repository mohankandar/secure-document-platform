package com.securedoc.platform.application.routing.model;

import com.securedoc.platform.domain.identity.IntegrationConnectionId;
import com.securedoc.platform.domain.routing.RoutingMarkerType;
import com.securedoc.platform.domain.routing.RoutingScanRegion;
import com.securedoc.platform.domain.routing.RuleScope;

public record RoutingRuleInput(String destinationLabel, RoutingMarkerType markerType, String markerValue,
                               RoutingScanRegion scanRegion, IntegrationConnectionId destinationConnectionId,
                               boolean enabled,
                               /* Task 0307: null keeps a rule's scope (LIVE_ONLY for a new rule). */
                               RuleScope appliesTo,
                               /* Task 0312: null keeps the rule's choice (off for a new rule). */
                               Boolean alsoToDocumentStore) {
    public RoutingRuleInput(String destinationLabel, RoutingMarkerType markerType, String markerValue,
                            RoutingScanRegion scanRegion, IntegrationConnectionId destinationConnectionId, boolean enabled,
                            RuleScope appliesTo) {
        this(destinationLabel, markerType, markerValue, scanRegion, destinationConnectionId, enabled, appliesTo, null);
    }
    public RoutingRuleInput(String destinationLabel, RoutingMarkerType markerType, String markerValue,
                            RoutingScanRegion scanRegion, IntegrationConnectionId destinationConnectionId, boolean enabled) {
        this(destinationLabel, markerType, markerValue, scanRegion, destinationConnectionId, enabled, null, null);
    }
}
