package com.securedoc.platform.api.controller;

import com.securedoc.platform.api.context.RequestContextResolver;
import com.securedoc.platform.api.security.RequireCapability;
import com.securedoc.platform.api.security.UserCapability;
import com.securedoc.platform.application.business.admin.BusinessAdminConfigurationService;
import com.securedoc.platform.application.exception.ValidationException;
import com.securedoc.platform.application.lifecycle.service.RecordRetentionService;
import com.securedoc.platform.domain.error.LvErrorCode;
import com.securedoc.platform.domain.lifecycle.TenantLifecyclePolicy;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * How many years the entity keeps the records about the work (cases, audit, intake; never document content) after a
 * case ends. The Business admin sets it and is shown first what fewer years would make due; IT reads it.
 */
@RestController
@RequestMapping("/api/v1/business-admin/record-retention")
public class RecordRetentionController {
    private final BusinessAdminConfigurationService settings;
    private final RecordRetentionService retention;
    private final RequestContextResolver contextResolver;

    public RecordRetentionController(BusinessAdminConfigurationService settings, RecordRetentionService retention,
                                     RequestContextResolver contextResolver) {
        this.settings = settings;
        this.retention = retention;
        this.contextResolver = contextResolver;
    }

    public record RecordRetentionResponse(int years, int minYears, int maxYears, int defaultYears) {
        static RecordRetentionResponse of(int years) {
            return new RecordRetentionResponse(years, TenantLifecyclePolicy.MIN_RECORD_RETENTION_YEARS,
                    TenantLifecyclePolicy.MAX_RECORD_RETENTION_YEARS, TenantLifecyclePolicy.DEFAULT_RECORD_RETENTION_YEARS);
        }
    }

    /** {@code fewerYearsUnderstood}: the Business admin confirmed that fewer years erase the records counted now. */
    public record UpdateRecordRetentionRequest(Integer years, Boolean fewerYearsUnderstood) {
    }

    /** Counts only: the cases, audit rows and intake rows the next daily run would erase with these years. */
    public record RecordRetentionDueResponse(int years, long cases, long auditRows, long intakeRows) {
    }

    @GetMapping
    @RequireCapability({UserCapability.TENANT_POLICY_MANAGE, UserCapability.TECHNICAL_ADMIN_VIEW})
    public ResponseEntity<RecordRetentionResponse> get(HttpServletRequest request) {
        var principal = contextResolver.resolvePrincipal(request);
        return ResponseEntity.ok(RecordRetentionResponse.of(retention.years(principal.tenantId())));
    }

    @GetMapping("/due")
    @RequireCapability(UserCapability.TENANT_POLICY_MANAGE)
    public ResponseEntity<RecordRetentionDueResponse> due(@RequestParam("years") int years, HttpServletRequest request) {
        var principal = contextResolver.resolvePrincipal(request);
        try {
            var due = retention.due(principal.tenantId(), years);
            return ResponseEntity.ok(new RecordRetentionDueResponse(years, due.cases(), due.auditRows(), due.intakeRows()));
        } catch (IllegalArgumentException e) {
            throw new ValidationException(LvErrorCode.CFG_001, "Records about the work are kept 1 to 30 years");
        }
    }

    @PutMapping
    @RequireCapability(UserCapability.TENANT_POLICY_MANAGE)
    public ResponseEntity<RecordRetentionResponse> update(@RequestBody UpdateRecordRetentionRequest body,
                                                          HttpServletRequest request) {
        if (body == null || body.years() == null) {
            throw new ValidationException(LvErrorCode.CFG_001, "The years to keep the records are required");
        }
        var principal = contextResolver.resolvePrincipal(request);
        int saved = retention.years(principal.tenantId());
        boolean understood = Boolean.TRUE.equals(body.fewerYearsUnderstood());
        if (body.years() < saved && !understood) {
            com.securedoc.platform.application.port.out.WorkRecordsPort.Due due;
            try {
                due = retention.due(principal.tenantId(), body.years());
            } catch (IllegalArgumentException e) {
                throw new ValidationException(LvErrorCode.CFG_001, "Records about the work are kept 1 to 30 years");
            }
            if (mustConfirm(saved, body.years(), due.cases(), due.auditRows(), due.intakeRows(), understood)) {
                throw new ValidationException(LvErrorCode.CFG_001,
                        "Fewer years erase records that are kept now: confirm to go ahead");
            }
        }
        var policy = settings.updateRecordRetentionYears(principal.tenantId(), principal.actorId(),
                contextResolver.resolveCorrelationId(request), body.years());
        return ResponseEntity.ok(RecordRetentionResponse.of(policy.recordRetentionYears()));
    }

    /**
     * Fewer years that would erase anything now are saved only once the Business admin confirmed it, whatever screen
     * or client sends them; more years, the same years, or fewer that erase nothing need no confirmation.
     */
    static boolean mustConfirm(int savedYears, int years, long cases, long auditRows, long intakeRows, boolean understood) {
        return years < savedYears && cases + auditRows + intakeRows > 0 && !understood;
    }
}
