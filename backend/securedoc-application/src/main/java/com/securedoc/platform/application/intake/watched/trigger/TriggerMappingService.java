package com.securedoc.platform.application.intake.watched.trigger;

import com.documentplatform.fields.FieldDefinition;
import com.securedoc.platform.application.error.LvErrorCodes;
import com.securedoc.platform.application.exception.ValidationException;
import com.securedoc.platform.application.port.out.TriggerMappingRepository;
import com.securedoc.platform.application.service.AuditService;
import com.securedoc.platform.domain.audit.AuditAction;
import com.securedoc.platform.domain.error.LvErrorCode;
import com.securedoc.platform.domain.identity.ActorId;
import com.securedoc.platform.domain.identity.CorrelationId;
import com.securedoc.platform.domain.identity.TenantId;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TreeSet;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Task 0293: how each of an entity's watched folders finds and reads its trigger file. Every save is a new version;
 * going back adds a version equal to an earlier one. The audit names versions, the format and field keys, never a
 * path or a value. Test reads a sample through a rule and stores nothing.
 */
public final class TriggerMappingService {

    /** The rule in use and its version (null: the installed default). */
    public record Current(Integer version, TriggerFileRule rule) { }

    /** What Test found for one of our fields. A sensitive field's value is never returned. */
    public record FieldResult(String key, boolean found, String value, boolean masked) {
        @Override public String toString() { return "FieldResult[" + key + ", found=" + found + "]"; }
    }

    /**
     * What Test found: a refusal (its LexaVault code and the setting it came from), or each field's result. Task 0304:
     * {@code drop}, when names were sent, says whether a drop holding them would be taken now or would wait, and why.
     */
    public record TestResult(String refusalCode, String refusedAt, List<FieldResult> fields, String priority,
                             String level, List<String> files, List<String> notFound, TriggerFileRule.DropCheck drop) {
        public TestResult(String refusalCode, String refusedAt, List<FieldResult> fields, String priority,
                          String level, List<String> files, List<String> notFound) {
            this(refusalCode, refusedAt, fields, priority, level, files, notFound, null);
        }

        TestResult withDrop(TriggerFileRule.DropCheck check) {
            return new TestResult(refusalCode, refusedAt, fields, priority, level, files, notFound, check);
        }

        @Override public String toString() { return "TestResult[refusal=" + refusalCode + "]"; }
    }

    private final TriggerMappingRepository repository;
    private final TriggerFileReaderPort reader;
    private final Function<TenantId, List<FieldDefinition>> activeFields;
    private final AuditService auditService;
    private final Clock clock;
    private final String installedTriggerName;
    private final TriggerFileDiscoveryPort discovery;

    public TriggerMappingService(TriggerMappingRepository repository, TriggerFileReaderPort reader,
                                 Function<TenantId, List<FieldDefinition>> activeFields, AuditService auditService,
                                 Clock clock, String installedTriggerName) {
        this(repository, reader, activeFields, auditService, clock, installedTriggerName, example -> {
            throw new ValidationException(LvErrorCode.CFG_001, "Start from an example is not available");
        });
    }

    public TriggerMappingService(TriggerMappingRepository repository, TriggerFileReaderPort reader,
                                 Function<TenantId, List<FieldDefinition>> activeFields, AuditService auditService,
                                 Clock clock, String installedTriggerName, TriggerFileDiscoveryPort discovery) {
        this.discovery = Objects.requireNonNull(discovery);
        this.repository = Objects.requireNonNull(repository);
        this.reader = Objects.requireNonNull(reader);
        this.activeFields = Objects.requireNonNull(activeFields);
        this.auditService = Objects.requireNonNull(auditService);
        this.clock = clock == null ? Clock.systemUTC() : clock;
        this.installedTriggerName = Objects.requireNonNull(installedTriggerName);
    }

    public Current current(TenantId tenantId, String folderKey) {
        return repository.active(tenantId, folderKey)
                .map(stored -> new Current(stored.version(), stored.rule()))
                .orElseGet(() -> new Current(null, TriggerFileRule.lexaVaultJson(installedTriggerName)));
    }

    /** One of the entity's case fields a mapping may fill (no value). */
    /** {@code required}: required or Primary, the fields a drop without them is refused for (MISSING_REQUIRED_IDENTIFIER). */
    public record MappableField(String key, String label, boolean sensitive, boolean required) { }

    /** The entity's case fields, in their order, for the mapping screen. */
    public List<MappableField> fields(TenantId tenantId) {
        return activeFields.apply(tenantId).stream()
                .map(d -> new MappableField(d.key().value(), d.spec().label(), d.spec().sensitive(),
                        d.spec().required() || d.spec().primary())).toList();
    }

    public List<StoredTriggerMapping> versions(TenantId tenantId, String folderKey) {
        return repository.versions(tenantId, folderKey);
    }

    public StoredTriggerMapping save(TenantId tenantId, ActorId actorId, String folderKey, TriggerFileRule rule,
                                     CorrelationId correlationId) {
        requireUsable(tenantId, rule);
        return add(tenantId, actorId, folderKey, rule, null, correlationId);
    }

    /** Go back: a new version equal to an earlier one (checked again against today's fields). */
    public StoredTriggerMapping restore(TenantId tenantId, ActorId actorId, String folderKey, int version,
                                        CorrelationId correlationId) {
        StoredTriggerMapping earlier = repository.version(tenantId, folderKey, version)
                .orElseThrow(() -> new ValidationException(LvErrorCode.CFG_001, "There is no such version"));
        requireUsable(tenantId, earlier.rule());
        return add(tenantId, actorId, folderKey, earlier.rule(), version, correlationId);
    }

    private StoredTriggerMapping add(TenantId tenantId, ActorId actorId, String folderKey, TriggerFileRule rule,
                                     Integer restoredFrom, CorrelationId correlationId) {
        TriggerFileRule before = current(tenantId, folderKey).rule();
        StoredTriggerMapping saved = repository.add(tenantId, folderKey, rule, restoredFrom, actorId, Instant.now(clock));
        String detail = "version=" + saved.version() + " format=" + rule.format()
                + (restoredFrom == null ? "" : " restoredFrom=" + restoredFrom)
                + " changed=" + String.join(",", changed(before, rule));
        auditService.recordSuccess(tenantId, actorId, AuditAction.WATCHED_FOLDER_TRIGGER_MAPPING_CHANGED,
                "WatchedFolder", folderKey, correlationId, detail);
        return saved;
    }

    /** Reads a sample through the rule given (or the folder's own). Nothing is stored or audited. */
    public TestResult test(TenantId tenantId, String folderKey, TriggerFileRule rule, String sample) {
        return test(tenantId, folderKey, rule, sample == null ? new byte[0] : sample.getBytes(StandardCharsets.UTF_8));
    }

    /** Task 0304: the sample as the file's own bytes (an .xlsx, a UTF-16 text). Nothing is stored or audited. */
    public TestResult test(TenantId tenantId, String folderKey, TriggerFileRule rule, byte[] sample) {
        return test(tenantId, folderKey, rule, sample, null);
    }

    /** At most this many names in a drop sent to Test, each at most {@link #MAX_DROP_NAME} characters. */
    public static final int MAX_DROP_NAMES = 1000;
    public static final int MAX_DROP_NAME = 255;

    /**
     * Task 0304 (design 2a): as above; with {@code dropNames} (the names in a drop, as the sender writes them), also
     * whether that drop would be taken now or would wait, and why. Names only; nothing is stored, logged or audited.
     */
    public TestResult test(TenantId tenantId, String folderKey, TriggerFileRule rule, byte[] sample,
                           List<String> dropNames) {
        TriggerFileRule used = rule != null ? rule : current(tenantId, folderKey).rule();
        TriggerFileRule.DropCheck check = null;
        if (dropNames != null) {
            if (dropNames.size() > MAX_DROP_NAMES
                    || dropNames.stream().anyMatch(n -> n != null && n.length() > MAX_DROP_NAME)) {
                throw new ValidationException(LvErrorCode.CFG_001, "Too many names, or a name too long");
            }
            check = used.checkDrop(dropNames);
        }
        return read(tenantId, used, sample).withDrop(check);
    }

    private TestResult read(TenantId tenantId, TriggerFileRule used, byte[] sample) {
        if (used.format() == TriggerFileRule.Format.LEXAVAULT_JSON) {
            throw new ValidationException(LvErrorCode.CFG_001, "Test reads the customer's own trigger files");
        }
        requireUsable(tenantId, used);
        byte[] content = sample == null ? new byte[0] : sample;
        TriggerFileReading reading = reader.read(used, content);
        if (reading.isRefused()) {
            return new TestResult(LvErrorCodes.forIntakeRejection(reading.refusal()).code(), reading.refusedAt(),
                    List.of(), null, null, List.of(), List.of());
        }
        Map<String, Boolean> sensitive = activeFields.apply(tenantId).stream()
                .collect(Collectors.toMap(d -> d.key().value(), d -> d.spec().sensitive(), (a, b) -> a));
        List<FieldResult> fields = new ArrayList<>();
        for (String key : used.fields().keySet()) {
            String value = reading.identifiers().get(key);
            boolean masked = value != null && sensitive.getOrDefault(key, true);
            fields.add(new FieldResult(key, value != null, masked ? null : value, masked));
        }
        return new TestResult(null, null, fields,
                reading.priority() == null ? null : reading.priority().name(),
                reading.level() == null ? null : reading.level().name(),
                reading.files() == null ? List.of() : reading.files().stream().map(TriggerFileReading.ListedFile::name).toList(),
                reading.notFound());
    }

    /**
     * Task 0304: lists what an example trigger file holds, so the admin picks fields instead of typing paths. The
     * example is held for this call only: never stored, logged or audited (as Test). A found value is shown only when
     * it does not look sensitive (the reader's rule); the screen masks a picked sensitive case field as well.
     */
    public TriggerFileDiscoveryPort.Discovery discover(TenantId tenantId, String folderKey, byte[] example) {
        Objects.requireNonNull(tenantId, "tenantId");
        Objects.requireNonNull(folderKey, "folderKey");
        if (example == null || example.length == 0) {
            throw new ValidationException(LvErrorCode.CFG_001, "An example file is needed");
        }
        if (example.length > TriggerFileReaderPort.MAX_BYTES) {
            throw new ValidationException(LvErrorCode.CFG_001, "The example is over the size limit");
        }
        return discovery.discover(example);
    }

    /** Refuses a rule with problems, or one naming a field the entity does not have. */
    private void requireUsable(TenantId tenantId, TriggerFileRule rule) {
        List<String> problems = new ArrayList<>(rule.problems());
        if (!rule.fields().isEmpty()) {
            var known = activeFields.apply(tenantId).stream().map(d -> d.key().value()).collect(Collectors.toSet());
            for (String key : rule.fields().keySet()) {
                if (!known.contains(key)) problems.add("fields: this entity has no case field " + key);
            }
        }
        if (!problems.isEmpty()) throw new ValidationException(LvErrorCode.CFG_001, String.join("; ", problems));
    }

    /** The settings and field keys that differ (names only). */
    static List<String> changed(TriggerFileRule a, TriggerFileRule b) {
        TreeSet<String> out = new TreeSet<>();
        if (a.format() != b.format()) out.add("format");
        if (!a.pattern().equals(b.pattern())) out.add("pattern");
        TreeSet<String> keys = new TreeSet<>(a.fields().keySet());
        keys.addAll(b.fields().keySet());
        for (String key : keys) {
            if (!Objects.equals(a.fields().get(key), b.fields().get(key))) out.add("fields." + key);
        }
        if (!Objects.equals(a.filesPath(), b.filesPath()) || !Objects.equals(a.fileNamePath(), b.fileNamePath())
                || !Objects.equals(a.documentIdPath(), b.documentIdPath())
                || !Objects.equals(a.replacesPath(), b.replacesPath())) out.add("files");
        if (!Objects.equals(a.priorityPath(), b.priorityPath()) || !a.priorityWords().equals(b.priorityWords())) out.add("priority");
        if (!Objects.equals(a.levelPath(), b.levelPath()) || !a.levelWords().equals(b.levelWords())) out.add("level");
        if (!Objects.equals(a.entityCheckPath(), b.entityCheckPath())
                || !Objects.equals(a.entityCheckValue(), b.entityCheckValue())) out.add("entityCheck");
        if (!a.layout().equals(b.layout())) out.add("layout");
        if (!a.readiness().equals(b.readiness())) out.add("readiness");
        return out.isEmpty() ? List.of("none") : List.copyOf(out);
    }
}
