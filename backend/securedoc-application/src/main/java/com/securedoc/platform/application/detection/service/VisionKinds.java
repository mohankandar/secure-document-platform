package com.securedoc.platform.application.detection.service;

import com.securedoc.platform.domain.finding.EntityType;
import com.securedoc.platform.domain.vision.VisionPageResult;

import java.util.EnumSet;
import java.util.Set;

/**
 * The picture kinds the vision model is asked for: those that stand for a kind the entity has on
 * ({@link VisionFindings#type}). A kind that is off is never asked, so it is never looked for or weighed.
 */
public final class VisionKinds {

    private VisionKinds() {
    }

    public static Set<VisionPageResult.Kind> asked(Set<EntityType> enabled) {
        Set<VisionPageResult.Kind> asked = EnumSet.noneOf(VisionPageResult.Kind.class);
        for (VisionPageResult.Kind kind : VisionPageResult.Kind.values()) {
            if (VisionFindings.type(kind, enabled) != null) asked.add(kind);
        }
        return asked;
    }
}
