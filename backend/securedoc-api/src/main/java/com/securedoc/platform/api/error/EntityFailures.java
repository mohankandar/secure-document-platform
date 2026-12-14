package com.securedoc.platform.api.error;

import com.documentplatform.errors.FailureLog;
import com.documentplatform.errors.PlatformCode;
import com.documentplatform.errors.PlatformError;
import com.securedoc.platform.domain.identity.TenantId;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Task 0271 (owner 01:02, round 11): which entity each failure LexaVault records belongs to, so Support › Status shows an
 * entity only its own failures. Platform-core's {@link FailureLog} keeps the failures install-wide and knows no entity;
 * this keeps reference to entity for as many failures as the log keeps (references and entity ids only, never a value).
 * A failure recorded without an entity (before sign-in, or by platform-core itself) belongs to no entity: it is shown
 * only to our support (the platform-operations role, design chat 01:12), never to an entity's IT admin. Per server, as
 * the failure log is.
 */
public final class EntityFailures {

    private final Map<String, TenantId> byReference = new LinkedHashMap<>() {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, TenantId> eldest) {
            return size() > FailureLog.KEEP;
        }
    };

    /** Records the failure in the failure log (its log line and reference) and, with an entity, whose it is. */
    public String record(PlatformCode code, TenantId tenantId) {
        String reference = FailureLog.record(Objects.requireNonNull(code));
        if (tenantId != null && reference != null) {
            synchronized (byReference) {
                byReference.put(reference, tenantId);
            }
        }
        return reference;
    }

    /** The entity's own recent failures, at most {@code limit}, in the failure log's order. */
    public List<PlatformError> recent(TenantId tenantId, int limit) {
        return recent(tenantId, false, limit);
    }

    /**
     * The entity's own recent failures and, with {@code withoutEntity} (our support only), the failures that belong to no
     * entity; never another entity's. At most {@code limit}, in the failure log's order.
     */
    public List<PlatformError> recent(TenantId tenantId, boolean withoutEntity, int limit) {
        Objects.requireNonNull(tenantId);
        List<PlatformError> all = FailureLog.recent(FailureLog.KEEP);
        synchronized (byReference) {
            return all.stream().filter(e -> {
                TenantId owner = e.reference() == null ? null : byReference.get(e.reference());
                return owner == null ? withoutEntity : tenantId.equals(owner);
            }).limit(limit).toList();
        }
    }
}
