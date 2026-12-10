package com.securedoc.platform.application.intake.type;

import com.securedoc.platform.application.exception.ValidationException;
import com.securedoc.platform.application.intake.CasePriorityService;
import com.securedoc.platform.application.intake.watched.WatchedFolderSettingsService;
import com.securedoc.platform.application.port.out.IntegrationConnectionRepository;
import com.securedoc.platform.application.port.out.SourceIntakeTypes;
import com.securedoc.platform.application.service.AuditService;
import com.securedoc.platform.domain.audit.AuditAction;
import com.securedoc.platform.domain.error.LvErrorCode;
import com.securedoc.platform.domain.identity.ActorId;
import com.securedoc.platform.domain.identity.CorrelationId;
import com.securedoc.platform.domain.identity.TenantId;
import com.securedoc.platform.domain.integration.IntegrationConnection;
import com.securedoc.platform.domain.integration.IntegrationPurpose;
import com.securedoc.platform.domain.intake.IntakeType;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

/**
 * Task 0307 (R12): each intake source (push API, polling, scanner, an entity's watched folder, the installed folder)
 * is LIVE or MIGRATION. Admin, Integrations only; every change audited (old and new type, no values).
 */
public final class SourceIntakeTypeService {
    /** The installed folder's source key (as case priorities use it). */
    public static final String INSTALLED_FOLDER_KEY = CasePriorityService.folder(WatchedFolderSettingsService.INSTALLED_FOLDER);

    public record SourceType(String sourceKey, String name, String kind, IntakeType intakeType) { }

    private final IntegrationConnectionRepository connections;
    private final SourceIntakeTypes types;
    private final AuditService audit;

    public SourceIntakeTypeService(IntegrationConnectionRepository connections, SourceIntakeTypes types, AuditService audit) {
        this.connections = Objects.requireNonNull(connections);
        this.types = Objects.requireNonNull(types);
        this.audit = Objects.requireNonNull(audit);
    }

    /**
     * The installed folder first, then every receiving source of the entity: its connections for taking documents in,
     * pushed to LexaVault (inbound) or fetched by it (a polling source is stored outbound; task 0308).
     */
    public List<SourceType> list(TenantId tenantId) {
        List<SourceType> out = new ArrayList<>();
        out.add(new SourceType(INSTALLED_FOLDER_KEY, "Installed folder", "WATCHED_FOLDER",
                types.of(tenantId, INSTALLED_FOLDER_KEY)));
        for (IntegrationConnection c : connections.findByTenantId(tenantId)) {
            if (c.purpose() != IntegrationPurpose.INGESTION_SOURCE) continue;
            String key = c.id().value().toString();
            out.add(new SourceType(key, c.name(), c.providerType().name(), types.of(tenantId, key)));
        }
        return out;
    }

    public SourceType set(TenantId tenantId, ActorId actorId, CorrelationId correlationId, String sourceKey, String type) {
        if (sourceKey == null || sourceKey.isBlank()) throw new ValidationException(LvErrorCode.CFG_006, "Intake source is required");
        IntakeType wanted;
        try {
            wanted = IntakeType.valueOf(Objects.requireNonNull(type, "type").trim().toUpperCase(Locale.ROOT));
        } catch (RuntimeException e) {
            throw new ValidationException(LvErrorCode.CFG_006, "Intake type must be LIVE or MIGRATION");
        }
        SourceType source = list(tenantId).stream().filter(s -> s.sourceKey().equals(sourceKey.trim())).findFirst()
                .orElseThrow(() -> new ValidationException(LvErrorCode.CFG_006, "Intake source was not found for this entity"));
        if (source.intakeType() == wanted) return source;
        if (!types.set(tenantId, source.sourceKey(), wanted, actorId)) {
            throw new ValidationException(LvErrorCode.CFG_006, "Intake source was not found for this entity");
        }
        audit.recordSuccess(tenantId, actorId, AuditAction.SOURCE_INTAKE_TYPE_CHANGED, "IntakeSource", source.sourceKey(),
                correlationId, "Intake type changed: from=" + source.intakeType() + ", to=" + wanted + ", kind=" + source.kind());
        return new SourceType(source.sourceKey(), source.name(), source.kind(), wanted);
    }
}
