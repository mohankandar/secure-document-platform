package com.securedoc.platform.application.settings.engine;

import com.securedoc.platform.application.port.out.PageImagePort;
import com.securedoc.platform.application.port.out.SensitiveContentAnalysisPort;
import com.securedoc.platform.application.port.out.VisionModelPort;
import com.securedoc.platform.domain.vision.VisionPageResult;
import com.securedoc.platform.domain.identity.TenantId;

import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;

/**
 * Task 0351 step 4: one connector per AI model. Each request goes to the connector of the model its case chose
 * ({@link CaseModelScope}); the install's model, or none chosen, goes to the install's connector exactly as before.
 * A connector for another model is made the first time a case asks for it (same server, limits and timeouts; only the
 * model differs) and kept. The model was checked against the server's list when it was chosen.
 */
public final class CaseModelRouting {

    private CaseModelRouting() {
    }

    /** The text model's connectors. Per-entity AI profiles of the install keep their own model, as before. */
    public static SensitiveContentAnalysisPort text(SensitiveContentAnalysisPort install, String installModel,
                                                    Function<String, SensitiveContentAnalysisPort> forModel) {
        Pick<SensitiveContentAnalysisPort> pick = new Pick<>(install, installModel, forModel);
        return new SensitiveContentAnalysisPort() {
            @Override
            public AnalysisOutput analyze(AnalysisRequest request) {
                return pick.of(CaseModelScope.current().text()).analyze(request);
            }

            @Override
            public boolean mayCoverSeveralPages(TenantId tenantId) {
                return pick.of(CaseModelScope.current().text()).mayCoverSeveralPages(tenantId);
            }
        };
    }

    /** The picture model's connectors (the first check's, or the manager's re-read with its own prompt). */
    public static VisionModelPort picture(VisionModelPort install, String installModel,
                                          Function<String, VisionModelPort> forModel) {
        Pick<VisionModelPort> pick = new Pick<>(install, installModel, forModel);
        return new VisionModelPort() {
            @Override
            public VisionPageResult read(PageImagePort.PageImage image, int page) {
                return pick.of(CaseModelScope.current().picture()).read(image, page);
            }
        };
    }

    /** The install's connector for its own model or none; another model's, made once. */
    static final class Pick<T> {
        private final T install;
        private final String installModel;
        private final Function<String, T> forModel;
        private final Map<String, T> made = new ConcurrentHashMap<>();

        Pick(T install, String installModel, Function<String, T> forModel) {
            this.install = Objects.requireNonNull(install);
            this.installModel = installModel == null ? "" : installModel.strip();
            this.forModel = Objects.requireNonNull(forModel);
        }

        T of(String model) {
            if (model == null || model.isBlank() || model.strip().equals(installModel)) return install;
            return made.computeIfAbsent(model.strip(), m -> Objects.requireNonNull(forModel.apply(m), m));
        }

        int made() {
            return made.size();
        }
    }
}
