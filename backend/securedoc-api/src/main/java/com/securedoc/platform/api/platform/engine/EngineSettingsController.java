package com.securedoc.platform.api.platform.engine;

import com.securedoc.platform.api.config.AiRuntimeProperties;
import com.securedoc.platform.api.licensing.PlatformLicence;
import com.securedoc.platform.api.security.RequireCapability;
import com.securedoc.platform.api.security.UserCapability;
import com.securedoc.platform.api.context.RequestContextResolver;
import com.securedoc.platform.ai.analysis.AiServerModels;
import com.securedoc.platform.application.service.AuditService;
import com.securedoc.platform.application.port.out.EngineProfiles;
import com.securedoc.platform.application.settings.engine.EngineChoice;
import com.securedoc.platform.application.settings.engine.EngineSettingsService;
import com.securedoc.platform.domain.audit.AuditAction;
import com.securedoc.platform.domain.identity.CorrelationId;
import jakarta.servlet.http.HttpServletRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Task 0351: Platform Operations' "Engine settings" (Admin › Health). Viewed with Technical Admin view, changed by
 * Platform Operations only. A change writes a new engine profile, which reaches new cases only; each choice it moves is
 * audited ({@code ENGINE_SETTING_CHANGED}: choice, from, to, the new profile's id). The rules are
 * {@link EngineSettingsService}'s.
 */
@RestController
@RequestMapping("/api/v1/platform-admin/engine-settings")
public class EngineSettingsController {

    private static final Logger log = LoggerFactory.getLogger(EngineSettingsController.class);

    private final EngineSettingsService settings;
    private final RequestContextResolver contextResolver;
    private final AuditService auditService;
    private final EngineProofs proofs;

    @org.springframework.beans.factory.annotation.Autowired
    public EngineSettingsController(EngineProfiles profiles, AiRuntimeProperties ai, PlatformLicence licence,
                                    @Value("${securedoc.ai.vision.base-url:}") String visionBaseUrl,
                                    RequestContextResolver contextResolver, AuditService auditService) {
        this(new EngineSettingsService(profiles, choice -> offered(choice, ai, visionBaseUrl), licence::testEnvironment),
                contextResolver, auditService, EngineProofs.shipped());
    }

    EngineSettingsController(EngineSettingsService settings, RequestContextResolver contextResolver,
                             AuditService auditService, EngineProofs proofs) {
        this.settings = settings;
        this.contextResolver = contextResolver;
        this.auditService = auditService;
        this.proofs = proofs;
    }

    /**
     * One row: the choice's stable name, its value, default, the values on offer now, why it cannot change, and the
     * last merge proof that ran with its value (null: not proven).
     */
    public record Choice(String name, String value, String defaultValue, List<String> offered, boolean changeable,
                         String whyNot, LastProven lastProven) {
    }

    /** The date ({@code yyyy-mm-dd}) and round of the last merge proof that ran with a value. */
    public record LastProven(String date, String round) {
    }

    public record Settings(String profileId, Instant savedAt, String savedBy, List<Choice> choices) {
    }

    /** {@code profileId}: the profile the page showed; {@code values}: the choices to change, by name. */
    public record Change(String profileId, Map<String, String> values) {
    }

    @GetMapping
    @RequireCapability(UserCapability.TECHNICAL_ADMIN_VIEW)
    public Settings get() {
        return settings(settings.view());
    }

    @PutMapping
    @RequireCapability(UserCapability.PLATFORM_OPERATIONS)
    public Settings change(@RequestBody Change body, HttpServletRequest request) {
        var principal = contextResolver.resolvePrincipal(request);
        UUID basedOn = body == null || body.profileId() == null ? null : parse(body.profileId());
        var saved = settings.change(body == null ? null : body.values(), basedOn, principal.actorId().toString());
        CorrelationId correlation = contextResolver.resolveCorrelationId(request);
        for (var moved : saved.moved()) {
            auditService.recordSuccess(principal.tenantId(), principal.actorId(), AuditAction.ENGINE_SETTING_CHANGED,
                    "PlatformAdmin", "engine-settings", correlation, "choice=" + moved.choice().key() + " from="
                            + shown(moved.from()) + " to=" + shown(moved.to()) + " profile=" + saved.profile().id());
        }
        log.info("ENGINE_SETTINGS_CHANGED profile={} changed={}", saved.profile().id(),
                String.join(",", saved.moved().stream().map(m -> m.choice().key()).toList()));
        return get();
    }

    private Settings settings(EngineSettingsService.View view) {
        return new Settings(view.profileId().toString(), view.savedAt(), view.savedBy(), view.rows().stream()
                .map(r -> new Choice(r.choice().key(), r.value(), r.defaultValue(), r.offered(), r.changeable(),
                        r.whyNot(), proofs.last(r.choice(), r.value())
                        .map(p -> new LastProven(p.date().toString(), p.round())).orElse(null)))
                .toList());
    }

    /** For a model choice, the models its AI server lists (empty when it does not answer); nothing for the others. */
    static Optional<List<String>> offered(EngineChoice choice, AiRuntimeProperties ai, String visionBaseUrl) {
        if (choice == EngineChoice.TEXT_AI_MODEL) return AiServerModels.offered(ai.getBaseUrl(), ai.getApiKey());
        if (choice == EngineChoice.PICTURE_AI_MODEL) {
            String link = visionBaseUrl == null || visionBaseUrl.isBlank() ? ai.getBaseUrl() : visionBaseUrl;
            return AiServerModels.offered(link, ai.getApiKey());
        }
        return Optional.empty();
    }

    private static UUID parse(String id) {
        try {
            return UUID.fromString(id.strip());
        } catch (IllegalArgumentException notAnId) {
            return null;
        }
    }

    private static String shown(String value) {
        return value == null || value.isEmpty() ? "none" : value;
    }
}
