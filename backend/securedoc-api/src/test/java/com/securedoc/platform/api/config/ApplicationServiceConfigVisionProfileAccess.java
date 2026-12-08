package com.securedoc.platform.api.config;

import com.securedoc.platform.ai.analysis.VisionProfile;

/** Test access to {@link ApplicationServiceConfig#visionProfile(String)} (task 0283). */
public final class ApplicationServiceConfigVisionProfileAccess {

    private ApplicationServiceConfigVisionProfileAccess() {
    }

    public static VisionProfile visionProfile(String visionModel) {
        return ApplicationServiceConfig.visionProfile(visionModel);
    }
}
