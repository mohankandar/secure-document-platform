package com.securedoc.platform.application.casefields;

import com.documentplatform.crypto.CryptoException;
import com.documentplatform.crypto.CustomerId;
import com.documentplatform.crypto.fingerprint.Fingerprinter;
import com.documentplatform.fields.FieldDefinition;
import com.documentplatform.fields.FieldDefinitions;
import com.documentplatform.fields.FieldScope;
import com.documentplatform.fields.FieldSet;
import com.documentplatform.fields.FieldValidator;
import com.documentplatform.fields.FieldValue;
import com.documentplatform.fields.SearchMode;
import com.documentplatform.fields.ValidValue;
import com.documentplatform.fields.ValueError;
import com.documentplatform.fields.delivery.FieldDelivery;
import com.documentplatform.fields.values.FieldValues;
import com.documentplatform.fields.values.FieldValuesError;
import com.documentplatform.fields.values.FieldValuesException;
import com.documentplatform.fields.values.RecordRef;
import com.documentplatform.fields.values.RecordValues;
import com.securedoc.platform.application.exception.IntakeValidationException;
import com.securedoc.platform.application.exception.TechnicalDependency;
import com.securedoc.platform.application.exception.TechnicalDependencyException;
import com.securedoc.platform.application.exception.TechnicalFailureCode;
import com.securedoc.platform.application.intake.model.IntakeRejectionCode;
import com.securedoc.platform.application.port.out.CaseFieldLock;
import com.securedoc.platform.domain.identity.BusinessRecordId;
import com.securedoc.platform.domain.identity.TenantId;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * Task 0061: the values of LexaVault's case fields, kept by platform-core's {@code platform-fields}: one business record
 * per primary value and entity, which many cases point to. Sensitive values are stored only sealed with the customer's
 * keys and are opened only when asked for. No value is in a log, an exception or a text form here.
 */
public final class CaseFieldService {
    public static final String PRODUCT = "LEXAVAULT";
    public static final String RECORD_TYPE = "business-record";
    private static final Logger log = LoggerFactory.getLogger(CaseFieldService.class);
    private static final int MAX_SENSITIVE_MATCHES = 500;

    private final FieldDefinitions definitions;
    private final FieldValues values;
    private final CaseFieldLock lock;
    private final Fingerprinter fingerprinter;
    private final CustomerId customer;

    /** @param fingerprinter null without a key service (local development only): sensitive values are then refused */
    public CaseFieldService(FieldDefinitions definitions, FieldValues values, CaseFieldLock lock,
                            Fingerprinter fingerprinter, CustomerId customer) {
        this.definitions = Objects.requireNonNull(definitions);
        this.values = Objects.requireNonNull(values);
        this.lock = Objects.requireNonNull(lock);
        this.fingerprinter = fingerprinter;
        this.customer = Objects.requireNonNull(customer);
    }

    public static FieldScope scope(TenantId tenantId) {
        return FieldScope.of(tenantId.value(), PRODUCT);
    }

    private static RecordRef ref(TenantId tenantId, BusinessRecordId id) {
        return RecordRef.of(scope(tenantId), RECORD_TYPE, id.value().toString());
    }

    /** The entity's active fields in display order. Refused while they are not set up for intake. */
    public List<FieldDefinition> definitions(TenantId tenantId) {
        List<FieldDefinition> active = active(tenantId);
        if (active.isEmpty()) {
            throw new IntakeValidationException(IntakeRejectionCode.IDENTIFIER_CONFIGURATION_MISSING,
                    "Case fields are not set up for this entity");
        }
        if (active.stream().filter(d -> d.spec().primary()).count() != 1) {
            throw new IntakeValidationException(IntakeRejectionCode.IDENTIFIER_CONFIGURATION_INVALID,
                    "Exactly one active case field must be Primary");
        }
        return active;
    }

    public List<FieldDefinition> active(TenantId tenantId) {
        return definitions.active(scope(tenantId)).stream().sorted(ORDER).toList();
    }

    static final Comparator<FieldDefinition> ORDER = Comparator
            .comparingInt((FieldDefinition d) -> d.spec().displayOrder()).thenComparing(d -> d.key().value());

    /**
     * The business record for these values: the one with the same primary value (missing fields are added, equal values
     * stay, a different value is refused), or a new one.
     */
    public CaseFieldSnapshot resolveOrCreate(TenantId tenantId, Map<String, String> supplied) {
        lock.using(tenantId);
        List<FieldDefinition> active = definitions(tenantId);
        Map<String, List<FieldValue>> given = given(active, supplied);
        for (FieldDefinition definition : active) {
            if ((definition.spec().required() || definition.spec().primary()) && !given.containsKey(definition.key().value())) {
                throw new IntakeValidationException(IntakeRejectionCode.MISSING_REQUIRED_IDENTIFIER,
                        "Missing required case field: " + definition.spec().label(),
                        "Case field " + definition.spec().label() + " is required");
            }
        }
        requireKeys(active, given);
        FieldValues.Claim claim;
        try {
            claim = values.claim(ref(tenantId, BusinessRecordId.generate()), given);
        } catch (CryptoException refused) {
            throw keyService(refused);
        } catch (FieldValuesException refused) {
            throw refused(refused, active);
        }
        BusinessRecordId id = BusinessRecordId.fromString(claim.record().recordId());
        return new CaseFieldSnapshot(id, claim.created(), List.of());
    }

    /**
     * Task 0268 part 5: the record whose primary value(s) are these, if any. Read only: never creates or claims a record
     * (unlike {@link #resolveOrCreate}). Empty when a primary value is missing or invalid, or the key service does not
     * answer: the warning that uses it is then not shown, and saving still checks as before.
     */
    public java.util.Optional<BusinessRecordId> findByPrimary(TenantId tenantId, Map<String, String> supplied) {
        List<FieldDefinition> active = active(tenantId);
        Map<String, List<FieldValue>> given;
        try {
            given = given(active, supplied);
        } catch (IntakeValidationException invalid) {
            return java.util.Optional.empty();
        }
        Map<String, FieldValue> primary = new LinkedHashMap<>();
        for (FieldDefinition definition : active) {
            if (!definition.spec().primary()) continue;
            List<FieldValue> sent = given.get(definition.key().value());
            if (sent == null || sent.size() != 1) return java.util.Optional.empty();
            primary.put(definition.key().value(), sent.get(0));
        }
        if (primary.isEmpty()) return java.util.Optional.empty();
        try {
            return values.findByPrimary(scope(tenantId), RECORD_TYPE, primary)
                    .map(ref -> BusinessRecordId.fromString(ref.recordId()));
        } catch (CryptoException | FieldValuesException refused) {
            return java.util.Optional.empty();
        }
    }

    /** Whether sensitive values can be kept: only with a key service. */
    public boolean sensitiveAvailable() {
        return fingerprinter != null;
    }

    private void requireKeys(List<FieldDefinition> active, Map<String, List<FieldValue>> given) {
        if (fingerprinter != null) return;
        for (FieldDefinition definition : active) {
            if (definition.spec().sensitive() && given.containsKey(definition.key().value())) throw noKeyService();
        }
    }

    private static TechnicalDependencyException noKeyService() {
        return new TechnicalDependencyException(TechnicalDependency.KEY_SERVICE, TechnicalFailureCode.KEY_SERVICE_REFUSED,
                false, "A sensitive case field needs the key service, and none is set up", null);
    }

    /** The values by the fields' own keys. The names and values sent are not echoed. */
    private static Map<String, List<FieldValue>> given(List<FieldDefinition> active, Map<String, String> supplied) {
        Map<String, FieldDefinition> byKey = new LinkedHashMap<>();
        active.forEach(d -> byKey.put(d.key().folded(), d));
        Map<String, List<FieldValue>> given = new LinkedHashMap<>();
        if (supplied != null) {
            for (Map.Entry<String, String> entry : supplied.entrySet()) {
                if (entry.getKey() == null || entry.getValue() == null) continue;
                List<FieldValue> sent = CaseFieldText.read(entry.getValue());
                if (sent.isEmpty()) continue;
                FieldDefinition definition = byKey.get(entry.getKey().trim().toLowerCase(Locale.ROOT));
                if (definition == null) {
                    throw new IntakeValidationException(IntakeRejectionCode.UNKNOWN_IDENTIFIER, "Unknown case field",
                            "Every case field sent must be one of this entity's case fields");
                }
                if (given.put(definition.key().value(), sent) != null) {
                    throw new IntakeValidationException(IntakeRejectionCode.INVALID_IDENTIFIER_VALUE,
                            "Case field sent twice: " + definition.spec().label(),
                            "Case field " + definition.spec().label() + " was sent twice");
                }
            }
        }
        return given;
    }

    private static RuntimeException refused(FieldValuesException e, List<FieldDefinition> active) {
        if (e.code() == FieldValuesError.VALUES_INVALID && !e.problems().isEmpty()) {
            var problem = e.problems().getFirst();
            String label = label(active, problem.key() == null ? "" : problem.key().value());
            IntakeRejectionCode code = problem.code() == ValueError.VALUE_REQUIRED
                    ? IntakeRejectionCode.MISSING_REQUIRED_IDENTIFIER
                    : problem.code() == ValueError.FIELD_UNKNOWN || problem.code() == ValueError.FIELD_INACTIVE
                    ? IntakeRejectionCode.UNKNOWN_IDENTIFIER : IntakeRejectionCode.INVALID_IDENTIFIER_VALUE;
            // The platform's messages name the field and its rule, never a value.
            return new IntakeValidationException(code, problem.message(),
                    "Case field " + label + " breaks its rule (type, length, pattern or allowed values)");
        }
        if (e.code() == FieldValuesError.VALUES_CONFLICT) {
            // Task 0113: the fields that differ, by their keys (platform-core 1.2.0; the message was read before).
            List<String> labels = active.stream().filter(d -> e.conflictingKeys().contains(d.key()))
                    .map(d -> d.spec().label()).toList();
            String named = labels.isEmpty() ? "values" : String.join(", ", labels);
            return new IntakeValidationException(IntakeRejectionCode.IDENTIFIER_CONFLICT,
                    "Case field conflicts with the existing record: " + named,
                    "Case field " + named + " differs from the existing case with the same Primary field");
        }
        return e;
    }

    private static String label(List<FieldDefinition> active, String key) {
        return active.stream().filter(d -> d.key().value().equals(key)).map(d -> d.spec().label()).findFirst().orElse("sent");
    }

    /** A record's values for a screen, without any sensitive value. Empty when its values were erased. */
    public CaseFieldSnapshot get(BusinessRecordId id, TenantId tenantId) {
        return get(id, tenantId, active(tenantId), false);
    }

    /** As above, for a list: the entity's fields are read once by the caller. */
    public CaseFieldSnapshot get(BusinessRecordId id, TenantId tenantId, List<FieldDefinition> active) {
        return get(id, tenantId, active, false);
    }

    /** With the sensitive values, for the roles allowed to see them. Hidden when the key service does not answer. */
    public CaseFieldSnapshot getWithSensitive(BusinessRecordId id, TenantId tenantId) {
        return get(id, tenantId, active(tenantId), true);
    }

    private CaseFieldSnapshot get(BusinessRecordId id, TenantId tenantId, List<FieldDefinition> active, boolean sensitive) {
        RecordValues stored = read(ref(tenantId, id));
        if (stored == null) return new CaseFieldSnapshot(id, false, List.of());
        if (sensitive && stored.fields().values().stream().anyMatch(RecordValues.Field::hidden)) {
            try {
                stored = values.readSensitive(stored.ref());
            } catch (CryptoException closed) {
                log.warn("CASE_FIELDS_NOT_OPENED record={} code={}", id, closed.code().name());
            } catch (FieldValuesException gone) {
                if (gone.code() != FieldValuesError.VALUES_RECORD_UNKNOWN) throw gone;
            }
        }
        List<CaseFieldSnapshot.Value> shown = new ArrayList<>();
        for (FieldDefinition definition : active) {
            RecordValues.Field field = stored.field(definition.key().value()).orElse(null);
            if (field == null || field.count() == 0) continue;
            String text = field.hidden() ? CaseFieldSnapshot.HIDDEN
                    : CaseFieldText.shown(field.values().stream().map(ValidValue::display).toList());
            shown.add(new CaseFieldSnapshot.Value(definition.key().value(), definition.spec().label(), text,
                    definition.spec().primary(), definition.spec().searchable(), definition.spec().displayable(),
                    definition.spec().displayOrder(), field.sensitive()));
        }
        return new CaseFieldSnapshot(id, false, shown);
    }

    private RecordValues read(RecordRef ref) {
        try {
            return values.read(ref);
        } catch (FieldValuesException e) {
            if (e.code() == FieldValuesError.VALUES_RECORD_UNKNOWN) return null;
            throw e;
        }
    }

    /**
     * Every active field's value for a delivery, sensitive ones opened: the plain texts by key, and the same as
     * platform-core's delivery format (key, type and value, with the list of a multi-value field). Values that can't be
     * opened stop the delivery; it is never sent without them.
     */
    public Delivery forDelivery(BusinessRecordId id, TenantId tenantId) {
        List<FieldDefinition> active = active(tenantId);
        RecordValues stored = read(ref(tenantId, id));
        if (stored == null) return Delivery.NONE;
        if (stored.fields().values().stream().anyMatch(RecordValues.Field::hidden)) {
            if (fingerprinter == null) throw noKeyService();
            try {
                stored = values.readSensitive(stored.ref());
            } catch (CryptoException closed) {
                throw keyService(closed);
            }
        }
        Map<String, String> texts = new LinkedHashMap<>();
        Map<String, List<FieldValue>> sent = new LinkedHashMap<>();
        for (FieldDefinition definition : active) {
            List<ValidValue> held = stored.values(definition.key().value());
            if (held.isEmpty()) continue;
            List<FieldValue> display = held.stream().map(ValidValue::display).toList();
            texts.put(definition.key().value(), CaseFieldText.shown(display));
            sent.put(definition.key().value(), display);
        }
        // Checked without "required": a case from before a field became required is still delivered.
        FieldSet set = FieldSet.of(active.stream().map(d -> d.spec().toBuilder().required(false).build()).toList());
        var valid = set.validate(sent);
        return new Delivery(Map.copyOf(texts), valid.accepted() && !sent.isEmpty() ? FieldDelivery.write(set, valid) : null, set);
    }

    /**
     * Task 0107: every active field with its entered values as people read them, sensitive ones opened, for the check of
     * the case's documents. In memory only: never logged, never stored again. Empty when the values were erased. Values
     * that can't be opened stop the check, as they stop a delivery.
     */
    public List<Entered> forCheck(BusinessRecordId id, TenantId tenantId) {
        List<FieldDefinition> active = active(tenantId);
        RecordValues stored = read(ref(tenantId, id));
        if (stored == null) return List.of();
        if (stored.fields().values().stream().anyMatch(RecordValues.Field::hidden)) {
            if (fingerprinter == null) throw noKeyService();
            try {
                stored = values.readSensitive(stored.ref());
            } catch (CryptoException closed) {
                throw keyService(closed);
            }
        }
        List<Entered> out = new ArrayList<>();
        for (FieldDefinition definition : active) {
            RecordValues.Field field = stored.field(definition.key().value()).orElse(null);
            List<String> texts = field == null ? List.of()
                    : field.values().stream().map(v -> CaseFieldText.shown(v.display())).toList();
            out.add(new Entered(definition, texts, field != null && field.sensitive()));
        }
        return out;
    }

    /**
     * Task 0107: the record's values as an intake sends them (key to text, an address in its parts, several values
     * joined), sensitive ones opened, so a person's correction can be applied to them. In memory only.
     */
    public Map<String, String> supplied(BusinessRecordId id, TenantId tenantId) {
        RecordValues stored = read(ref(tenantId, id));
        if (stored == null) return Map.of();
        if (stored.fields().values().stream().anyMatch(RecordValues.Field::hidden)) {
            if (fingerprinter == null) throw noKeyService();
            try {
                stored = values.readSensitive(stored.ref());
            } catch (CryptoException closed) {
                throw keyService(closed);
            }
        }
        Map<String, String> out = new LinkedHashMap<>();
        for (FieldDefinition definition : active(tenantId)) {
            List<ValidValue> held = stored.values(definition.key().value());
            if (held.isEmpty()) continue;
            List<String> texts = new ArrayList<>();
            for (ValidValue v : held) {
                if (v.display() instanceof FieldValue.Address a) {
                    texts.add(CaseFieldText.address(a.street(), a.street2(), a.city(), a.state(), a.zip(), a.country()));
                } else {
                    texts.add(((FieldValue.Text) v.display()).value());
                }
            }
            out.put(definition.key().value(), CaseFieldText.several(texts));
        }
        return out;
    }

    /**
     * Task 0107: a person corrected values of this record (same Primary value). Each value is checked by its field's
     * rules; a value breaking them is refused as at intake, naming the field, never the value.
     */
    public void correct(BusinessRecordId id, TenantId tenantId, Map<String, String> supplied) {
        lock.using(tenantId);
        List<FieldDefinition> active = definitions(tenantId);
        Map<String, List<FieldValue>> given = given(active, supplied);
        requireKeys(active, given);
        try {
            values.update(ref(tenantId, id), given);
        } catch (CryptoException refused) {
            throw keyService(refused);
        } catch (FieldValuesException refused) {
            throw refused(refused, active);
        }
    }

    /** One field and its entered values (task 0107). Its text names no value. */
    public record Entered(FieldDefinition definition, List<String> values, boolean sensitive) {
        public Entered {
            values = List.copyOf(values);
        }

        public String key() {
            return definition.key().value();
        }

        @Override
        public String toString() {
            return "Entered[" + key() + ", " + values.size() + " value(s)]";
        }
    }

    /** @param fieldList the field list the document was written with (null without values)
        @param document platform-core's field delivery document; null when there is nothing to send or a rule has changed since */
    public record Delivery(Map<String, String> texts, String document, FieldSet fieldList) {
        static final Delivery NONE = new Delivery(Map.of(), null, null);

        @Override
        public String toString() {
            return "Delivery[fields=" + texts.size() + "]";
        }
    }

    /**
     * The records whose searchable sensitive fields hold exactly this (keyed fingerprints; capitals and extra spaces
     * ignored). Nothing when the term can't be such a value, or the key service does not answer.
     */
    public List<UUID> findSensitive(TenantId tenantId, String term) {
        if (fingerprinter == null || term == null || term.isBlank()) return List.of();
        List<UUID> found = new ArrayList<>();
        for (FieldDefinition definition : active(tenantId)) {
            if (!definition.spec().sensitive() || !definition.spec().searchable()) continue;
            FieldValue value = FieldValue.text(term.trim());
            if (!FieldValidator.check(definition.spec(), value).ok()) continue;
            try {
                values.search(scope(tenantId), RECORD_TYPE, definition.key().value(), SearchMode.EXACT, value,
                        MAX_SENSITIVE_MATCHES).records().forEach(r -> found.add(UUID.fromString(r.recordId())));
            } catch (CryptoException closed) {
                log.warn("CASE_FIELD_SEARCH_NOT_DONE code={}", closed.code().name());
                return List.of();
            }
        }
        return found;
    }

    /**
     * Task 0104 (owner 2026-11-28): the contract's keyed fingerprint, kept with the case so a batch arriving after its
     * case-field values were erased still finds it. Made from the key fields (primary and required), each normalised by
     * its own rule, with the entity's fingerprint key; never a plain hash, never a value. The first is by the current key
     * version, the others by older usable versions (to find a case from before a key rotation). Empty without a key
     * service, when a key field is missing or invalid, or when the key service does not answer: the arrival then makes a
     * new case once the values are gone, never joins a wrong one.
     */
    public List<String> contractKeys(TenantId tenantId, Map<String, String> supplied) {
        if (fingerprinter == null || supplied == null) return List.of();
        List<FieldDefinition> active = active(tenantId);
        Map<String, List<FieldValue>> given;
        try {
            given = given(active, supplied);
        } catch (IntakeValidationException invalid) {
            return List.of();
        }
        StringBuilder canonical = new StringBuilder();
        for (FieldDefinition definition : active.stream().sorted(Comparator.comparing(d -> d.key().folded())).toList()) {
            if (!definition.spec().primary() && !definition.spec().required()) continue;
            List<FieldValue> sent = given.get(definition.key().value());
            if (sent == null || sent.isEmpty()) return List.of();
            List<String> normalised = new ArrayList<>();
            for (FieldValue value : sent) {
                var checked = FieldValidator.check(definition.spec(), value);
                if (!checked.ok()) return List.of();
                normalised.add(checked.valid().normalisedText());
            }
            normalised.sort(Comparator.naturalOrder());
            canonical.append(definition.key().folded()).append('\u0000');
            normalised.forEach(v -> canonical.append(v).append('\u0001'));
            canonical.append('\u0002');
        }
        if (canonical.isEmpty()) return List.of();
        String context = "lexavault-contract:" + tenantId.value();
        try {
            List<String> keys = new ArrayList<>();
            keys.add(fingerprinter.fingerprint(customer, context, canonical.toString()).text());
            for (var older : fingerprinter.searchTerms(customer, context, canonical.toString())) {
                if (!keys.contains(older.text())) keys.add(older.text());
            }
            return List.copyOf(keys);
        } catch (CryptoException closed) {
            log.warn("CASE_CONTRACT_KEY_NOT_MADE code={}", closed.code().name());
            return List.of();
        }
    }

    /**
     * Task 0311 (3.2): the case's primary identifier for its footprint. The key is the primary field's normalised value,
     * fingerprinted with the entity's key under its own purpose ({@code lexavault-footprint:<entity>:<field>}), so a person
     * who types the contract number on Cases > History finds it ({@link #footprintSearchKeys}); the case's contract key
     * mixes in every required field and could not be typed. The value itself is shown only when the field is not
     * sensitive. Empty without a key service, without a primary field or value, or when the value is invalid.
     */
    public Optional<FootprintIdentifier> footprintIdentifier(TenantId tenantId, Map<String, String> supplied) {
        if (fingerprinter == null || supplied == null) return Optional.empty();
        Optional<FieldDefinition> primary = active(tenantId).stream().filter(d -> d.spec().primary())
                .min(Comparator.comparing(d -> d.key().folded()));
        if (primary.isEmpty()) return Optional.empty();
        String value = supplied.entrySet().stream().filter(e -> folded(e.getKey()).equals(primary.get().key().folded()))
                .map(Map.Entry::getValue).filter(v -> v != null && !v.isBlank()).findFirst().orElse(null);
        String normalised = value == null ? null : normalised(primary.get(), value);
        if (normalised == null) return Optional.empty();
        try {
            String key = fingerprinter.fingerprint(customer, footprintContext(tenantId, primary.get()), normalised).text();
            boolean shown = !primary.get().spec().sensitive() && normalised.length() <= 64;
            return Optional.of(new FootprintIdentifier(key, shown ? normalised : null));
        } catch (CryptoException closed) {
            log.warn("CASE_FOOTPRINT_KEY_NOT_MADE code={}", closed.code().name());
            return Optional.empty();
        }
    }

    /** Task 0311: the keys a typed primary identifier may have in the footprint, by every usable key version. */
    public List<String> footprintSearchKeys(TenantId tenantId, String typed) {
        if (fingerprinter == null || typed == null || typed.isBlank()) return List.of();
        Optional<FieldDefinition> primary = active(tenantId).stream().filter(d -> d.spec().primary())
                .min(Comparator.comparing(d -> d.key().folded()));
        String normalised = primary.map(p -> normalised(p, typed)).orElse(null);
        if (normalised == null) return List.of();
        try {
            return fingerprinter.searchTerms(customer, footprintContext(tenantId, primary.get()), normalised).stream()
                    .map(f -> f.text()).distinct().toList();
        } catch (CryptoException closed) {
            return List.of();
        }
    }

    private static String footprintContext(TenantId tenantId, FieldDefinition field) {
        return "lexavault-footprint:" + tenantId.value() + ":" + field.key().folded();
    }

    private static String normalised(FieldDefinition field, String value) {
        List<FieldValue> read = CaseFieldText.read(value);
        if (read.isEmpty()) return null;
        var checked = FieldValidator.check(field.spec(), read.get(0));
        return checked.ok() ? checked.valid().normalisedText() : null;
    }

    /** Task 0311: the footprint's identifier key, and the value itself only when the field is not sensitive. */
    public record FootprintIdentifier(String key, String shown) {
    }

    /**
     * The values as they may take part in a plain digest of a request (the checks for repeats): each value of a sensitive
     * field replaced by its keyed fingerprint, so the digest tells nothing about it. One map per usable version of the
     * fingerprint key, the latest first; a request from before a key rotation matches one of the others.
     */
    public List<Map<String, String>> forDigest(TenantId tenantId, Map<String, String> supplied) {
        Map<String, FieldDefinition> sensitive = new LinkedHashMap<>();
        definitions.list(scope(tenantId)).stream().filter(d -> d.spec().sensitive())
                .forEach(d -> sensitive.put(d.key().folded(), d));
        boolean any = supplied.entrySet().stream().anyMatch(e -> sensitive.containsKey(folded(e.getKey()))
                && !e.getValue().isBlank());
        if (!any) return List.of(supplied);
        if (fingerprinter == null) throw noKeyService();
        try {
            List<Map<String, String>> forms = new ArrayList<>();
            for (int version : fingerprinter.usableVersions(customer).stream().sorted(Comparator.reverseOrder()).toList()) {
                Map<String, String> form = new LinkedHashMap<>();
                supplied.forEach((key, value) -> {
                    FieldDefinition field = sensitive.get(folded(key));
                    form.put(key, field == null || value.isBlank() ? value : fingerprinter.of(customer, version,
                            "lexavault-request:" + tenantId.value() + ":" + field.key().folded(), value.trim()).text());
                });
                forms.add(form);
            }
            return forms;
        } catch (CryptoException refused) {
            throw keyService(refused);
        }
    }

    private static String folded(String key) {
        return key == null ? "" : key.trim().toLowerCase(Locale.ROOT);
    }

    /** The key service's code decides: down, or refused. The exception holds ids and codes only. */
    static TechnicalDependencyException keyService(CryptoException e) {
        TechnicalFailureCode code = switch (e.code()) {
            case CRYPTO_KEY_SERVICE_UNREACHABLE, CRYPTO_KEY_SERVICE_TLS, CRYPTO_KEY_SERVICE_SEALED, CRYPTO_KEY_SERVICE_ERROR ->
                    TechnicalFailureCode.KEY_SERVICE_UNAVAILABLE;
            default -> TechnicalFailureCode.KEY_SERVICE_REFUSED;
        };
        return new TechnicalDependencyException(TechnicalDependency.KEY_SERVICE, code, true,
                "Key service: " + e.code().name(), e);
    }
}
