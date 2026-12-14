package com.securedoc.platform.api.config;

import com.securedoc.platform.application.detection.ownlabel.MrzZone;
import com.securedoc.platform.application.settings.DetectionSettings;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Configuration;

/**
 * Task 0398: sets the zone check's repair ({@code securedoc.detection.mrz-zone-repair.enabled}, default off) once at
 * startup, in every role, so that detection, the final check and the check of the redacted copy read a zone alike.
 */
@Configuration
public class MrzZoneRepairConfig {

    public MrzZoneRepairConfig(@Value(DetectionSettings.MRZ_ZONE_REPAIR_VALUE) boolean on) {
        MrzZone.repair(on);
    }
}
