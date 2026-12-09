package com.securedoc.platform.infrastructure.persistence.adapter;

import com.securedoc.platform.application.intake.watched.trigger.StoredTriggerMapping;
import com.securedoc.platform.application.intake.watched.trigger.TriggerFileRule;
import com.securedoc.platform.application.port.out.TriggerMappingRepository;
import com.securedoc.platform.domain.identity.ActorId;
import com.securedoc.platform.domain.identity.TenantId;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

import java.sql.Timestamp;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Table {@code watched_folder_trigger_mappings} (migration 108, task 0293): insert only. The version in use is
 * {@code watched_folder_settings.trigger_mapping_version}. The mapping column holds paths and words, never a value.
 */
@Component
public class JpaTriggerMappingRepositoryAdapter implements TriggerMappingRepository {
    private static final String COLUMNS = "version, format, trigger_pattern, mapping, restored_from, created_by, created_at";
    private static final ObjectMapper JSON = JsonMapper.builderWithJackson2Defaults().build();

    @PersistenceContext
    private EntityManager entityManager;

    @Override
    @Transactional(readOnly = true)
    public Optional<StoredTriggerMapping> active(TenantId tenantId, String folderKey) {
        return first(rows("""
                select m.version, m.format, m.trigger_pattern, m.mapping, m.restored_from, m.created_by, m.created_at
                  from watched_folder_settings s
                  join watched_folder_trigger_mappings m
                    on m.tenant_id = s.tenant_id and m.folder_key = s.folder_key and m.version = s.trigger_mapping_version
                 where s.tenant_id = :tenant and s.folder_key = :folder
                """, tenantId, folderKey, null));
    }

    @Override
    @Transactional(readOnly = true)
    public List<StoredTriggerMapping> versions(TenantId tenantId, String folderKey) {
        return rows("select " + COLUMNS + " from watched_folder_trigger_mappings"
                + " where tenant_id = :tenant and folder_key = :folder order by version desc", tenantId, folderKey, null);
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<StoredTriggerMapping> version(TenantId tenantId, String folderKey, int version) {
        return first(rows("select " + COLUMNS + " from watched_folder_trigger_mappings"
                + " where tenant_id = :tenant and folder_key = :folder and version = :version", tenantId, folderKey, version));
    }

    @Override
    @Transactional
    public StoredTriggerMapping add(TenantId tenantId, String folderKey, TriggerFileRule rule, Integer restoredFrom,
                                    ActorId createdBy, Instant createdAt) {
        Number last = (Number) entityManager.createNativeQuery(
                        "select coalesce(max(version), 0) from watched_folder_trigger_mappings"
                                + " where tenant_id = :tenant and folder_key = :folder")
                .setParameter("tenant", tenantId.value()).setParameter("folder", folderKey).getSingleResult();
        int version = last.intValue() + 1;
        // Two saves at once: the second meets the primary key and fails; nothing is overwritten.
        entityManager.createNativeQuery("""
                insert into watched_folder_trigger_mappings
                  (tenant_id, folder_key, version, format, trigger_pattern, mapping, restored_from, created_by, created_at)
                values (:tenant, :folder, :version, :format, :pattern, :mapping, :restored, :actor, :at)
                """)
                .setParameter("tenant", tenantId.value()).setParameter("folder", folderKey)
                .setParameter("version", version).setParameter("format", rule.format().name())
                .setParameter("pattern", rule.pattern()).setParameter("mapping", write(rule))
                .setParameter("restored", restoredFrom)
                .setParameter("actor", createdBy == null ? null : createdBy.value())
                .setParameter("at", Timestamp.from(createdAt))
                .executeUpdate();
        int updated = entityManager.createNativeQuery("""
                update watched_folder_settings set trigger_mapping_version = :version, updated_by = :actor, updated_at = :at
                 where tenant_id = :tenant and folder_key = :folder
                """)
                .setParameter("version", version).setParameter("actor", createdBy == null ? null : createdBy.value())
                .setParameter("at", Timestamp.from(createdAt))
                .setParameter("tenant", tenantId.value()).setParameter("folder", folderKey)
                .executeUpdate();
        if (updated == 0) {
            // The folder's level keeps its default (Standard) until Tenant IT sets one.
            entityManager.createNativeQuery("""
                    insert into watched_folder_settings (tenant_id, folder_key, trigger_mapping_version, updated_by, updated_at)
                    values (:tenant, :folder, :version, :actor, :at)
                    """)
                    .setParameter("tenant", tenantId.value()).setParameter("folder", folderKey)
                    .setParameter("version", version).setParameter("actor", createdBy == null ? null : createdBy.value())
                    .setParameter("at", Timestamp.from(createdAt))
                    .executeUpdate();
        }
        return new StoredTriggerMapping(version, rule, restoredFrom, createdBy, createdAt);
    }

    @SuppressWarnings("unchecked")
    private List<StoredTriggerMapping> rows(String sql, TenantId tenantId, String folderKey, Integer version) {
        var query = entityManager.createNativeQuery(sql)
                .setParameter("tenant", tenantId.value()).setParameter("folder", folderKey);
        if (version != null) query.setParameter("version", version);
        List<Object[]> rows = query.getResultList();
        return rows.stream().map(JpaTriggerMappingRepositoryAdapter::stored).toList();
    }

    private static Optional<StoredTriggerMapping> first(List<StoredTriggerMapping> rows) {
        return rows.isEmpty() ? Optional.empty() : Optional.of(rows.get(0));
    }

    private static StoredTriggerMapping stored(Object[] row) {
        int version = ((Number) row[0]).intValue();
        TriggerFileRule rule = read(TriggerFileRule.Format.valueOf(String.valueOf(row[1])), String.valueOf(row[2]),
                String.valueOf(row[3]));
        Integer restored = row[4] == null ? null : ((Number) row[4]).intValue();
        ActorId actor = row[5] == null ? null : ActorId.of(row[5] instanceof UUID u ? u : UUID.fromString(row[5].toString()));
        return new StoredTriggerMapping(version, rule, restored, actor, instant(row[6]));
    }

    private static Instant instant(Object value) {
        if (value instanceof Instant i) return i;
        if (value instanceof Timestamp t) return t.toInstant();
        if (value instanceof OffsetDateTime o) return o.toInstant();
        return Instant.parse(String.valueOf(value));
    }

    static String write(TriggerFileRule rule) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("fields", rule.fields());
        m.put("filesPath", rule.filesPath());
        m.put("fileNamePath", rule.fileNamePath());
        m.put("documentIdPath", rule.documentIdPath());
        m.put("replacesPath", rule.replacesPath());
        m.put("priorityPath", rule.priorityPath());
        m.put("priorityWords", rule.priorityWords());
        m.put("levelPath", rule.levelPath());
        m.put("levelWords", rule.levelWords());
        m.put("entityCheckPath", rule.entityCheckPath());
        m.put("entityCheckValue", rule.entityCheckValue());
        // Task 0304: the layout and the readiness live in the same JSON (no new column).
        TriggerFileRule.Layout layout = rule.layout();
        Map<String, Object> l = new LinkedHashMap<>();
        l.put("delimiter", layout.delimiter());
        l.put("header", layout.header());
        l.put("rows", layout.rows().name());
        l.put("listSeparator", layout.listSeparator());
        m.put("layout", l);
        TriggerFileRule.Readiness readiness = rule.readiness();
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("mode", readiness.mode().name());
        r.put("pattern", readiness.pattern());
        r.put("settleSeconds", readiness.settleSeconds());
        m.put("readiness", r);
        return JSON.writeValueAsString(m);
    }

    static TriggerFileRule read(TriggerFileRule.Format format, String pattern, String mapping) {
        Map<String, Object> m = JSON.readValue(mapping, new TypeReference<Map<String, Object>>() { });
        return new TriggerFileRule(format, pattern, words(m.get("fields")), text(m.get("filesPath")),
                text(m.get("fileNamePath")), text(m.get("documentIdPath")), text(m.get("replacesPath")),
                text(m.get("priorityPath")), words(m.get("priorityWords")), text(m.get("levelPath")),
                words(m.get("levelWords")), text(m.get("entityCheckPath")), text(m.get("entityCheckValue")),
                layout(m.get("layout")), readiness(m.get("readiness")));
    }

    /** A 0293 row has no layout: the default. */
    private static TriggerFileRule.Layout layout(Object value) {
        if (!(value instanceof Map<?, ?> l)) return null;
        return new TriggerFileRule.Layout(text(l.get("delimiter")), Boolean.TRUE.equals(l.get("header")),
                l.get("rows") == null ? null : TriggerFileRule.Rows.valueOf(l.get("rows").toString()),
                text(l.get("listSeparator")));
    }

    /** A 0293 row has no readiness: ready when the trigger file is there. */
    private static TriggerFileRule.Readiness readiness(Object value) {
        if (!(value instanceof Map<?, ?> r)) return null;
        return new TriggerFileRule.Readiness(
                r.get("mode") == null ? null : TriggerFileRule.ReadinessMode.valueOf(r.get("mode").toString()),
                text(r.get("pattern")), r.get("settleSeconds") instanceof Number n ? n.intValue() : 0);
    }

    private static String text(Object value) { return value == null ? null : value.toString(); }

    private static Map<String, String> words(Object value) {
        if (!(value instanceof Map<?, ?> map)) return Map.of();
        Map<String, String> out = new LinkedHashMap<>();
        map.forEach((k, v) -> { if (k != null && v != null) out.put(k.toString(), v.toString()); });
        return out;
    }
}
