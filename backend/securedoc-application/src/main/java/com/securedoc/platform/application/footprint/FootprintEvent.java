package com.securedoc.platform.application.footprint;

import java.time.Instant;
import java.util.Collections;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Task 0311 (R15): one event of a case's life, as kept in the case footprint for years. It holds counts, codes, names
 * and receipt numbers only: each kind has its own allow-list of facts, and a value is a number, a yes/no, or a short
 * code or name. Anything else is refused here, before it can reach the database (fail closed): never a sensitive value,
 * a document, a page or free text.
 */
public record FootprintEvent(UUID id, UUID tenantId, Instant occurredAt, UUID packageId, Kind kind,
                             String identifierKey, String identifierShown, Map<String, Object> about) {

    /** The events of a case's life (design 3.1), and the chain's own rows. */
    public enum Kind {
        INTAKE, PROCESSED, REVIEW_DECIDED, DELIVERED, SPLIT_DELIVERED, DELIVERY_UNCONFIRMED, DELIVERY_FAILED,
        FILES_ERASED, CASE_FIELDS_ERASED, CHAIN_STARTED, MONTH_REMOVED
    }

    /** What each kind may hold. A key not listed for its kind is refused. */
    static final Map<Kind, Set<String>> ALLOWED;

    static {
        Map<Kind, Set<String>> m = new EnumMap<>(Kind.class);
        m.put(Kind.INTAKE, Set.of("sourceKind", "sourceName", "intakeType", "documents", "pages"));
        m.put(Kind.PROCESSED, Set.of("documents", "pages", "covered", "seconds"));
        m.put(Kind.REVIEW_DECIDED, Set.of("decidedBy", "outcome", "trueReview", "systemReview", "itemsDecided"));
        m.put(Kind.DELIVERED, Set.of("documents", "pages", "receipt", "documentReceipts", "cycle"));
        m.put(Kind.SPLIT_DELIVERED, Set.of("destination", "pages", "receipt", "cycle"));
        m.put(Kind.DELIVERY_UNCONFIRMED, Set.of("destination", "documents", "pages", "cycle"));
        m.put(Kind.DELIVERY_FAILED, Set.of("destination", "code", "cycle"));
        m.put(Kind.FILES_ERASED, Set.of("originals", "redactedCopies", "keptHours", "onTime"));
        m.put(Kind.CASE_FIELDS_ERASED, Set.of("fields", "fieldNames"));
        m.put(Kind.CHAIN_STARTED, Set.of("olderRows", "olderHash"));
        m.put(Kind.MONTH_REMOVED, Set.of("month", "rows", "lastHash"));
        ALLOWED = Collections.unmodifiableMap(m);
    }

    /** A code, a name or a receipt number: letters, digits, spaces and a few marks, at most 80 characters. */
    private static final Pattern TOKEN = Pattern.compile("[\\p{L}\\p{N} _.:/#-]{1,80}");
    /**
     * A keyed fingerprint as platform-core's Fingerprinter writes it ({@code f<key version>.<43 base64url characters>},
     * at most 54 characters), never the identifier itself.
     */
    static final Pattern FINGERPRINT = Pattern.compile("f[1-9][0-9]{0,8}\\.[A-Za-z0-9_-]{43}");

    /**
     * Whether a text may be kept as a code, a name or a receipt number. A writer drops a fact that is not (a receipt
     * in an unexpected form), so the row is still written and the change it records never fails because of it.
     */
    public static boolean isToken(String text) {
        return text != null && TOKEN.matcher(text).matches();
    }

    public FootprintEvent {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(tenantId, "tenantId");
        Objects.requireNonNull(occurredAt, "occurredAt");
        Objects.requireNonNull(packageId, "packageId");
        Objects.requireNonNull(kind, "kind");
        if (identifierKey != null && !FINGERPRINT.matcher(identifierKey).matches()) {
            throw new IllegalArgumentException("identifierKey must be a keyed fingerprint");
        }
        if (identifierShown != null && !TOKEN.matcher(identifierShown).matches()) {
            throw new IllegalArgumentException("identifierShown is not a plain identifier");
        }
        Map<String, Object> checked = new LinkedHashMap<>();
        for (Map.Entry<String, Object> e : (about == null ? Map.<String, Object>of() : about).entrySet()) {
            if (!ALLOWED.get(kind).contains(e.getKey())) {
                throw new IllegalArgumentException(kind + " may not hold '" + e.getKey() + "'");
            }
            checked.put(e.getKey(), checkedValue(kind, e.getKey(), e.getValue()));
        }
        about = Collections.unmodifiableMap(checked);
    }

    private static Object checkedValue(Kind kind, String key, Object value) {
        if (value instanceof Integer || value instanceof Long) {
            if (((Number) value).longValue() < 0) throw new IllegalArgumentException(kind + "." + key + " is negative");
            return value;
        }
        if (value instanceof Boolean) return value;
        if (value instanceof String s && TOKEN.matcher(s).matches()) return s;
        // The value itself is never put in the message: it may be what must not be kept.
        throw new IllegalArgumentException(kind + "." + key + " must be a count, a yes/no or a short code or name");
    }
}
