package com.securedoc.platform.application.lifecycle.service;

import com.securedoc.platform.domain.identity.ActorId;
import com.securedoc.platform.domain.identity.CorrelationId;
import com.securedoc.platform.domain.identity.PackageId;
import com.securedoc.platform.domain.identity.TenantId;

/**
 * Task 0154: told when a case is cancelled, so it is closed like a rejected case (any files it still holds follow the
 * keep settings from the cancel). In the app: {@link PackageLifecycleService#recordCancelled}.
 */
@FunctionalInterface
public interface CancelledCases {
    void cancelled(PackageId packageId, TenantId tenantId, ActorId actorId, CorrelationId correlationId);
}
