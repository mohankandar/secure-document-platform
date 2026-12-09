package com.securedoc.platform.application.port.out;

import com.securedoc.platform.domain.identity.PackageId;
import com.securedoc.platform.domain.identity.TenantId;
import com.securedoc.platform.domain.intake.IntakeType;

/** Task 0307 (R12): the intake type a case recorded when it was made (LIVE for a case made before 0307). */
@FunctionalInterface
public interface CaseIntakeTypes {
    IntakeType of(TenantId tenantId, PackageId packageId);

    /** Every case is LIVE: today's behaviour exactly. */
    static CaseIntakeTypes allLive() { return (tenantId, packageId) -> IntakeType.LIVE; }
}
