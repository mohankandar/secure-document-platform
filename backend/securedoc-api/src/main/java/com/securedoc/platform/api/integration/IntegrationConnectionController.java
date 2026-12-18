package com.securedoc.platform.api.integration;

import com.securedoc.platform.domain.error.LvErrorCode;
import com.securedoc.platform.api.context.RequestContextResolver;
import com.securedoc.platform.api.security.RequireCapability;
import com.securedoc.platform.api.security.UserCapability;
import com.securedoc.platform.application.exception.ValidationException;
import com.securedoc.platform.application.integration.DraftConnectionTestService;
import com.securedoc.platform.application.integration.IntegrationConnectionService;
import com.securedoc.platform.application.integration.IntegrationConnectionService.ConnectionInput;
import com.securedoc.platform.domain.identity.IntegrationConnectionId;
import com.securedoc.platform.domain.integration.*;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.time.LocalTime;

@RestController
@RequestMapping("/api/v1/integrations")
public class IntegrationConnectionController {
    private final IntegrationConnectionService service;
    private final DraftConnectionTestService draftTestService;
    private final RequestContextResolver contextResolver;
    private final com.securedoc.platform.application.port.out.DestinationProfilePort destinationProfiles;

    public IntegrationConnectionController(IntegrationConnectionService service, DraftConnectionTestService draftTestService,
                                           RequestContextResolver contextResolver,
                                           com.securedoc.platform.application.port.out.DestinationProfilePort destinationProfiles) {
        this.destinationProfiles = destinationProfiles;
        this.service = service;
        this.draftTestService = draftTestService;
        this.contextResolver = contextResolver;
    }

    @GetMapping
    @RequireCapability(UserCapability.TENANT_INTEGRATION_MANAGE)
    public ResponseEntity<List<IntegrationConnectionResponse>> list(HttpServletRequest request) {
        var principal = contextResolver.resolvePrincipal(request);
        return ResponseEntity.ok(service.list(principal.tenantId()).stream().map(this::toResponse).toList());
    }

    /** R27-C2: whether this install has an export folder ({@code securedoc.delivery.type=local}). */
    @org.springframework.beans.factory.annotation.Value("${securedoc.delivery.type:}")
    private String deliveryType = "";

    /**
     * R27-C2: where the entity's finished cases go now: its own folder or document store, the install's folder, or
     * nowhere (switched off, or not set up). The kind and the connection's id only, never a path.
     */
    @GetMapping("/main-destination")
    @RequireCapability(UserCapability.TENANT_INTEGRATION_MANAGE)
    public ResponseEntity<Map<String, Object>> mainDestination(HttpServletRequest request) {
        var principal = contextResolver.resolvePrincipal(request);
        var choice = com.securedoc.platform.application.export.MainDestination.choose(service.list(principal.tenantId()),
                "local".equalsIgnoreCase(deliveryType.trim()));
        Map<String, Object> body = new java.util.LinkedHashMap<>();
        switch (choice) {
            case com.securedoc.platform.application.export.MainDestination.EntityFolder f -> {
                body.put("kind", "ENTITY_FOLDER");
                body.put("connectionId", f.connection().id().value());
            }
            case com.securedoc.platform.application.export.MainDestination.EntityStore s -> {
                body.put("kind", "ENTITY_STORE");
                body.put("connectionId", s.connection().id().value());
            }
            case com.securedoc.platform.application.export.MainDestination.SwitchedOff off -> {
                body.put("kind", "SWITCHED_OFF");
                body.put("connectionId", off.connection().id().value());
            }
            case com.securedoc.platform.application.export.MainDestination.InstallFolder i -> body.put("kind", "INSTALL_FOLDER");
            case com.securedoc.platform.application.export.MainDestination.NotSetUp n -> body.put("kind", "NOT_SET_UP");
        }
        return ResponseEntity.ok(body);
    }

    /** Task 0087: the destinations' published profiles in the installation's profile folder (names and codes only). */
    @GetMapping("/destination-profiles")
    @RequireCapability(UserCapability.TENANT_INTEGRATION_MANAGE)
    public ResponseEntity<List<com.securedoc.platform.application.port.out.DestinationProfilePort.Profile>> destinationProfiles() {
        return ResponseEntity.ok(destinationProfiles.list());
    }

    @GetMapping("/{connectionId}")
    @RequireCapability(UserCapability.TENANT_INTEGRATION_MANAGE)
    public ResponseEntity<IntegrationConnectionResponse> get(@PathVariable String connectionId, HttpServletRequest request) {
        var principal = contextResolver.resolvePrincipal(request);
        return ResponseEntity.ok(toResponse(service.get(principal.tenantId(), parseId(connectionId))));
    }

    @PostMapping
    @RequireCapability(UserCapability.TENANT_INTEGRATION_MANAGE)
    public ResponseEntity<IntegrationConnectionResponse> create(@RequestBody IntegrationConnectionRequest body,
                                                                 HttpServletRequest request) {
        var principal = contextResolver.resolvePrincipal(request);
        var created = service.create(principal.tenantId(), principal.actorId(), contextResolver.resolveCorrelationId(request),
                toInput(body, false));
        return ResponseEntity.ok(toResponse(created));
    }

    @PutMapping("/{connectionId}")
    @RequireCapability(UserCapability.TENANT_INTEGRATION_MANAGE)
    public ResponseEntity<IntegrationConnectionResponse> update(@PathVariable String connectionId,
                                                                 @RequestBody IntegrationConnectionRequest body,
                                                                 HttpServletRequest request) {
        var principal = contextResolver.resolvePrincipal(request);
        var updated = service.update(principal.tenantId(), parseId(connectionId), principal.actorId(),
                contextResolver.resolveCorrelationId(request), toInput(body, true));
        return ResponseEntity.ok(toResponse(updated));
    }

    @PostMapping("/{connectionId}/enable")
    @RequireCapability(UserCapability.TENANT_INTEGRATION_MANAGE)
    public ResponseEntity<IntegrationConnectionResponse> enable(@PathVariable String connectionId, HttpServletRequest request) {
        return setEnabled(connectionId, true, request);
    }

    @PostMapping("/{connectionId}/disable")
    @RequireCapability(UserCapability.TENANT_INTEGRATION_MANAGE)
    public ResponseEntity<IntegrationConnectionResponse> disable(@PathVariable String connectionId, HttpServletRequest request) {
        return setEnabled(connectionId, false, request);
    }

    /**
     * R27-C2 (design chat 18 Dec 08:45): IT stops using a main destination that is switched off, for good, with a
     * reason (audited). It stays in the list, marked retired; the entity then uses the install's folder or a new one.
     */
    @PostMapping("/{connectionId}/retire")
    @RequireCapability(UserCapability.TENANT_INTEGRATION_MANAGE)
    public ResponseEntity<IntegrationConnectionResponse> retire(@PathVariable String connectionId,
                                                                @RequestBody RetireRequest body, HttpServletRequest request) {
        var principal = contextResolver.resolvePrincipal(request);
        return ResponseEntity.ok(toResponse(service.retire(principal.tenantId(), parseId(connectionId),
                body == null ? null : body.reason(), principal.actorId(), contextResolver.resolveCorrelationId(request))));
    }

    /** R27-C2: why IT stops using the main destination. */
    public record RetireRequest(String reason) { }

    /**
     * Tests settings before they are saved. Same body as Save; {@code connectionId} (optional) names the saved
     * connection being edited, so an empty key reference reuses its stored key. Saves nothing and leaves health as it
     * was. The answer is only {@code works} and, if not, a fixed {@code reasonCode}.
     */
    @PostMapping("/test-draft")
    @RequireCapability(UserCapability.TENANT_INTEGRATION_MANAGE)
    public ResponseEntity<DraftConnectionTestResponse> testDraft(@RequestParam(name = "connectionId", required = false) String connectionId,
                                                                 @RequestBody IntegrationConnectionRequest body,
                                                                 HttpServletRequest request) {
        var principal = contextResolver.resolvePrincipal(request);
        IntegrationConnectionId id = connectionId == null || connectionId.isBlank() ? null : parseId(connectionId);
        var result = draftTestService.test(principal.tenantId(), id, principal.actorId(),
                contextResolver.resolveCorrelationId(request), toInput(body, id != null));
        return ResponseEntity.ok(new DraftConnectionTestResponse(result.works(), result.reasonCode()));
    }

    private ResponseEntity<IntegrationConnectionResponse> setEnabled(String connectionId, boolean enabled,
                                                                      HttpServletRequest request) {
        var principal = contextResolver.resolvePrincipal(request);
        return ResponseEntity.ok(toResponse(service.setEnabled(principal.tenantId(), parseId(connectionId), enabled,
                principal.actorId(), contextResolver.resolveCorrelationId(request))));
    }

    private ConnectionInput toInput(IntegrationConnectionRequest body, boolean update) {
        if (body == null) throw new ValidationException(LvErrorCode.CFG_003, "Integration connection request is required");
        boolean clearSecret = Boolean.TRUE.equals(body.clearSecretReference());
        boolean preserveSecret = update && body.secretReference() == null && !clearSecret;
        return new ConnectionInput(body.name(), body.description(), parse(body.purpose(), IntegrationPurpose.class, "purpose"),
                parse(body.direction(), IntegrationDirection.class, "direction"),
                parse(body.providerType(), IntegrationProviderType.class, "provider type"),
                parse(body.authenticationType(), IntegrationAuthenticationType.class, "authentication type"),
                body.clientPrincipal(), body.endpoint(), body.fileShareRoot(), clearSecret ? null : body.secretReference(), preserveSecret,
                body.timeoutSeconds(), body.retryMaxAttempts(), body.incompleteWindowHours(), body.maxDocumentsPerIntake(), body.maxPdfSizeBytes(), body.maxPdfPages(),
                parseOptional(body.pollingScheduleType(), IntegrationPollingScheduleType.class), body.pollingIntervalMinutes(), parseLocalTime(body.pollingLocalTime()),
                body.pollingTimeZone(), body.pollingBatchLimit(),
                parse(body.acknowledgementMode(), IntegrationAcknowledgementMode.class, "acknowledgement mode"),
                Boolean.TRUE.equals(body.enabled()), body.destination(),
                body.allowedHosts() == null ? null : new java.util.LinkedHashSet<>(body.allowedHosts()),
                body.clientCertificateAlso(), body.derivedChecks());
    }

    private <E extends Enum<E>> E parse(String raw, Class<E> type, String label) {
        if (raw == null || raw.isBlank()) throw new ValidationException(LvErrorCode.CFG_003, "Integration " + label + " is required");
        try {
            return Enum.valueOf(type, raw.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw new ValidationException(LvErrorCode.CFG_003, "Unsupported integration " + label);
        }
    }


    private <E extends Enum<E>> E parseOptional(String raw, Class<E> type) {
        if (raw == null || raw.isBlank()) return null;
        try { return Enum.valueOf(type, raw.trim().toUpperCase(Locale.ROOT)); }
        catch (IllegalArgumentException e) { throw new ValidationException(LvErrorCode.CFG_003, "Unsupported polling schedule type"); }
    }

    private LocalTime parseLocalTime(String raw) {
        if (raw == null || raw.isBlank()) return null;
        try { return LocalTime.parse(raw.trim()); }
        catch (RuntimeException e) { throw new ValidationException(LvErrorCode.CFG_003, "Polling local time must use HH:mm format"); }
    }

    private IntegrationConnectionId parseId(String raw) {
        try {
            return IntegrationConnectionId.fromString(raw);
        } catch (RuntimeException e) {
            throw new ValidationException(LvErrorCode.CFG_003, "Invalid integration connection id");
        }
    }

    private IntegrationConnectionResponse toResponse(IntegrationConnection connection) {
        return new IntegrationConnectionResponse(connection.id().value(), connection.name(), connection.description(),
                connection.purpose().name(), connection.direction().name(), connection.providerType().name(),
                connection.authenticationType().name(), connection.clientPrincipal(), connection.endpoint(), connection.fileShareRoot(),
                connection.secretConfigured(), connection.timeoutSeconds(), connection.retryMaxAttempts(), connection.incompleteWindowHours(),
                connection.maxDocumentsPerIntake(), connection.maxPdfSizeBytes(), connection.maxPdfPages(),
                connection.pollingScheduleType() == null ? null : connection.pollingScheduleType().name(), connection.pollingIntervalMinutes(),
                connection.pollingLocalTime() == null ? null : connection.pollingLocalTime().toString(), connection.pollingTimeZone(), connection.pollingBatchLimit(),
                connection.acknowledgementMode().name(), connection.enabled(), connection.configurationVersion(),
                connection.healthStatus().name(), connection.lastSuccessAt(), connection.lastFailureAt(),
                connection.lastFailureCategory(), connection.createdAt(), connection.updatedAt(), connection.destination(),
                new java.util.TreeSet<>(connection.allowedHosts()), connection.clientCertificateAlso(),
                connection.derivedChecks(), connection.retiredAt());
    }
}
