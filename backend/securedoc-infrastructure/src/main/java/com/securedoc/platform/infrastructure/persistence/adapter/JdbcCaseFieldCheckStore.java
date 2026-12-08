package com.securedoc.platform.infrastructure.persistence.adapter;

import com.securedoc.platform.application.port.out.CaseFieldCheckStore;
import com.securedoc.platform.domain.casefield.check.CaseFieldDocumentCheck.DocumentResult;
import com.securedoc.platform.domain.casefield.check.CaseFieldDocumentCheck.Result;
import com.securedoc.platform.domain.casefield.check.CaseFieldDocumentCheck.Source;
import com.securedoc.platform.domain.casefield.check.CaseFieldTextCheck.Outcome;
import com.securedoc.platform.domain.identity.ActorId;
import com.securedoc.platform.domain.identity.PackageId;
import com.securedoc.platform.domain.identity.TenantId;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Table case_field_checks (migration 095, task 0107) and case_field_check_documents (migration 102, task 0156). Field
 * keys, outcomes and results only, never a value.
 */
@Repository
public class JdbcCaseFieldCheckStore implements CaseFieldCheckStore {
    private static final String COLUMNS = "batch_number, state, outcomes, checked_at";
    private final NamedParameterJdbcTemplate jdbc;

    public JdbcCaseFieldCheckStore(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    private static final RowMapper<Stored> ROW = (rs, n) -> new Stored(rs.getInt("batch_number"),
            State.valueOf(rs.getString("state")), parse(rs.getString("outcomes")),
            rs.getTimestamp("checked_at").toInstant());

    @Override
    public Optional<Stored> find(TenantId tenantId, PackageId packageId, int batchNumber) {
        return jdbc.query("select " + COLUMNS + " from case_field_checks where tenant_id = :tenant and package_id = :package"
                        + " and batch_number = :batch", params(tenantId, packageId).addValue("batch", batchNumber), ROW)
                .stream().findFirst();
    }

    @Override
    public Optional<Stored> latest(TenantId tenantId, PackageId packageId) {
        return jdbc.query("select " + COLUMNS + " from case_field_checks where tenant_id = :tenant and package_id = :package"
                + " order by batch_number desc limit 1", params(tenantId, packageId), ROW).stream().findFirst();
    }

    @Override
    public void record(TenantId tenantId, PackageId packageId, int batchNumber, State state, Map<String, Outcome> outcomes,
                       Instant checkedAt) {
        jdbc.update("""
                insert into case_field_checks (id, tenant_id, package_id, batch_number, state, outcomes, checked_at)
                values (:id, :tenant, :package, :batch, :state, :outcomes, :at)
                on conflict (package_id, batch_number) do nothing
                """, params(tenantId, packageId).addValue("id", UUID.randomUUID()).addValue("batch", batchNumber)
                .addValue("state", state.name()).addValue("outcomes", format(outcomes))
                .addValue("at", Timestamp.from(checkedAt)));
    }

    @Override
    public boolean decide(TenantId tenantId, PackageId packageId, int batchNumber, State decided, ActorId actorId,
                          Instant at) {
        if (decided != State.KEPT && decided != State.CORRECTED) {
            throw new IllegalArgumentException("A person keeps or corrects; " + decided + " is no decision");
        }
        return jdbc.update("""
                update case_field_checks set state = :state, decided_at = :at, decided_by = :actor
                where tenant_id = :tenant and package_id = :package and batch_number = :batch and state = 'HELD'
                """, params(tenantId, packageId).addValue("batch", batchNumber).addValue("state", decided.name())
                .addValue("at", Timestamp.from(at)).addValue("actor", actorId.value().toString())) == 1;
    }

    @Override
    public boolean holdAgain(TenantId tenantId, PackageId packageId, int batchNumber, Map<String, Outcome> outcomes,
                             Instant at) {
        return jdbc.update("""
                update case_field_checks set state = 'HELD', outcomes = :outcomes, checked_at = :at
                where tenant_id = :tenant and package_id = :package and batch_number = :batch and state <> 'HELD'
                """, params(tenantId, packageId).addValue("batch", batchNumber).addValue("outcomes", format(outcomes))
                .addValue("at", Timestamp.from(at))) == 1;
    }

    @Override
    public Set<PackageId> held(TenantId tenantId) {
        List<UUID> ids = jdbc.queryForList("""
                select c.package_id from case_field_checks c
                where c.tenant_id = :tenant and c.state = 'HELD'
                  and c.batch_number = (select max(o.batch_number) from case_field_checks o where o.package_id = c.package_id)
                """, new MapSqlParameterSource("tenant", tenantId.value()), UUID.class);
        Set<PackageId> out = new LinkedHashSet<>();
        ids.forEach(id -> out.add(PackageId.of(id)));
        return out;
    }

    @Override
    public void recordDocuments(TenantId tenantId, PackageId packageId, int batchNumber, List<DocumentResult> results) {
        if (results.isEmpty()) return;
        UUID checkId = jdbc.query("select id from case_field_checks where tenant_id = :tenant and package_id = :package"
                        + " and batch_number = :batch", params(tenantId, packageId).addValue("batch", batchNumber),
                (rs, n) -> rs.getObject("id", UUID.class)).stream().findFirst()
                .orElseThrow(() -> new IllegalStateException("No case-field check recorded for this batch"));
        MapSqlParameterSource[] rows = results.stream().map(r -> new MapSqlParameterSource("id", UUID.randomUUID())
                .addValue("tenant", tenantId.value()).addValue("check", checkId).addValue("document", r.documentId())
                .addValue("key", r.fieldKey()).addValue("result", r.result().name())
                .addValue("source", r.source() == null ? null : r.source().name())
                .addValue("page", r.page())).toArray(MapSqlParameterSource[]::new);
        jdbc.batchUpdate("""
                insert into case_field_check_documents (id, tenant_id, check_id, document_id, field_key, result, source,
                                                        page_number)
                values (:id, :tenant, :check, :document, :key, :result, :source, :page)
                on conflict (check_id, document_id, field_key) do nothing
                """, rows);
    }

    @Override
    public List<DocumentResult> documents(TenantId tenantId, PackageId packageId, int batchNumber) {
        return jdbc.query("""
                select d.document_id, d.field_key, d.result, d.source, d.page_number
                from case_field_check_documents d join case_field_checks c on c.id = d.check_id
                where c.tenant_id = :tenant and c.package_id = :package and c.batch_number = :batch
                order by d.field_key, d.document_id
                """, params(tenantId, packageId).addValue("batch", batchNumber), (rs, n) -> new DocumentResult(
                rs.getObject("document_id", UUID.class), rs.getString("field_key"),
                Result.valueOf(rs.getString("result")),
                rs.getString("source") == null ? null : Source.valueOf(rs.getString("source")),
                (Integer) rs.getObject("page_number"), null));
    }

    private static MapSqlParameterSource params(TenantId tenantId, PackageId packageId) {
        return new MapSqlParameterSource("tenant", tenantId.value()).addValue("package", packageId.value());
    }

    static String format(Map<String, Outcome> outcomes) {
        return outcomes.entrySet().stream().map(e -> e.getKey() + "=" + e.getValue().name()).collect(Collectors.joining(","));
    }

    static Map<String, Outcome> parse(String stored) {
        Map<String, Outcome> out = new LinkedHashMap<>();
        if (stored == null || stored.isBlank()) return out;
        for (String pair : stored.split(",")) {
            int eq = pair.lastIndexOf('=');
            if (eq > 0) out.put(pair.substring(0, eq), Outcome.valueOf(pair.substring(eq + 1)));
        }
        return out;
    }
}
