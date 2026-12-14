package com.securedoc.platform.infrastructure.intake;

import com.securedoc.platform.application.port.out.CaseBatchStore;
import com.securedoc.platform.domain.document.version.DocumentVersionRecognition;
import com.securedoc.platform.domain.identity.PackageId;
import com.securedoc.platform.domain.identity.TenantId;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Task 0104: tables case_batches and case_batch_files and the version columns of documents (migration 094). Every file
 * a case ever received stays here for the life of the case, also after its original is purged: the document row may be
 * gone, the fingerprint is not.
 */
@Repository
public class JdbcCaseBatchStore implements CaseBatchStore, com.securedoc.platform.application.port.out.CaseBatchScope {

    private final NamedParameterJdbcTemplate jdbc;

    public JdbcCaseBatchStore(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public List<DocumentVersionRecognition.Known> knownVersions(TenantId tenantId, PackageId packageId) {
        return jdbc.query("""
                select f.document_id, coalesce(d.lineage_id, f.document_id) lineage_id, coalesce(d.version_number, 1) version_number,
                       f.sha256, f.size_bytes, f.name_hash, d.pdf_id_hash, d.xmp_id_hash, d.source_document_id_hash
                from case_batch_files f left join documents d on d.id = f.document_id and d.tenant_id = f.tenant_id
                where f.tenant_id = :tenant and f.package_id = :pkg and f.document_id is not null
                  and f.outcome <> 'SKIPPED_IDENTICAL'
                order by f.received_at, f.id
                """, params(tenantId, packageId), (rs, i) -> new DocumentVersionRecognition.Known(
                rs.getObject("document_id", UUID.class), rs.getObject("lineage_id", UUID.class), rs.getInt("version_number"),
                rs.getString("sha256"), rs.getLong("size_bytes"), rs.getString("name_hash"), rs.getString("pdf_id_hash"),
                rs.getString("xmp_id_hash"), rs.getString("source_document_id_hash")));
    }

    @Override
    public java.util.Optional<PackageId> openCaseFor(TenantId tenantId, UUID businessRecordId) {
        if (businessRecordId == null) return java.util.Optional.empty();
        List<UUID> ids = jdbc.queryForList("""
                select p.id from document_packages p
                left join package_lifecycles l on l.package_id = p.id
                where p.tenant_id = :tenant and p.business_record_id = :record
                  and p.status not in ('REJECTED', 'CANCELLED')
                  and not exists (select 1 from case_batch_holds h where h.holding_package_id = p.id and h.joined_at is null)
                order by p.created_at desc, p.id
                limit 1
                """, new MapSqlParameterSource("tenant", tenantId.value()).addValue("record", businessRecordId), UUID.class);
        return ids.stream().findFirst().map(PackageId::of);
    }

    @Override
    public java.util.Optional<PackageId> openCaseForContract(TenantId tenantId, List<String> contractKeys) {
        if (contractKeys == null || contractKeys.isEmpty()) return java.util.Optional.empty();
        List<UUID> ids = jdbc.queryForList("""
                select p.id from case_contract_keys k
                join document_packages p on p.id = k.package_id and p.tenant_id = k.tenant_id
                where k.tenant_id = :tenant and k.key_fingerprint in (:keys)
                  and p.status not in ('REJECTED', 'CANCELLED')
                  and not exists (select 1 from case_batch_holds h where h.holding_package_id = p.id and h.joined_at is null)
                order by p.created_at desc, p.id
                limit 1
                """, new MapSqlParameterSource("tenant", tenantId.value()).addValue("keys", contractKeys), UUID.class);
        return ids.stream().findFirst().map(PackageId::of);
    }

    @Override
    public void rememberContract(TenantId tenantId, PackageId packageId, String contractKey) {
        if (contractKey == null || contractKey.isBlank()) return;
        jdbc.update("""
                insert into case_contract_keys (id, tenant_id, package_id, key_fingerprint, created_at)
                select :id, p.tenant_id, p.id, :key, clock_timestamp()
                from document_packages p where p.id = :pkg and p.tenant_id = :tenant
                on conflict (package_id, key_fingerprint) do nothing
                """, params(tenantId, packageId).addValue("id", UUID.randomUUID()).addValue("key", contractKey));
    }

    @Override
    public void forgetContracts(TenantId tenantId, PackageId packageId) {
        jdbc.update("delete from case_contract_keys where tenant_id = :tenant and package_id = :pkg",
                params(tenantId, packageId));
    }

    @Override
    public List<String> contractKeysOf(TenantId tenantId, PackageId packageId) {
        return jdbc.queryForList("""
                select key_fingerprint from case_contract_keys where tenant_id = :tenant and package_id = :pkg
                order by created_at, key_fingerprint
                """, params(tenantId, packageId), String.class);
    }

    @Override
    public void hold(TenantId tenantId, PackageId holding, PackageId target) {
        int written = jdbc.update("""
                insert into case_batch_holds (holding_package_id, tenant_id, target_package_id, created_at)
                select h.id, h.tenant_id, t.id, clock_timestamp()
                from document_packages h join document_packages t on t.tenant_id = h.tenant_id
                where h.id = :holding and t.id = :target and h.tenant_id = :tenant
                on conflict (holding_package_id) do nothing
                """, new MapSqlParameterSource("tenant", tenantId.value()).addValue("holding", holding.value())
                .addValue("target", target.value()));
        // Fail closed: a hold that is not written would let the documents become a case of their own.
        if (written == 0 && heldFor(tenantId, holding).isEmpty()) {
            throw new IllegalStateException("The holding case could not be held for the contract's case");
        }
    }

    @Override
    public java.util.Optional<PackageId> heldFor(TenantId tenantId, PackageId holding) {
        return jdbc.queryForList("""
                select target_package_id from case_batch_holds
                where tenant_id = :tenant and holding_package_id = :holding and joined_at is null
                """, new MapSqlParameterSource("tenant", tenantId.value()).addValue("holding", holding.value()), UUID.class)
                .stream().findFirst().map(PackageId::of);
    }

    @Override
    public void holdDone(TenantId tenantId, PackageId holding, String outcome) {
        jdbc.update("""
                update case_batch_holds set joined_at = clock_timestamp(), outcome = :outcome
                where tenant_id = :tenant and holding_package_id = :holding and joined_at is null
                """, new MapSqlParameterSource("tenant", tenantId.value()).addValue("holding", holding.value())
                .addValue("outcome", outcome));
    }

    @Override
    public List<Held> waitingHolds(int limit) {
        return jdbc.query("""
                select h.tenant_id, h.holding_package_id, h.target_package_id from case_batch_holds h
                join external_intakes e on e.package_id = h.holding_package_id and e.tenant_id = h.tenant_id
                where h.joined_at is null and e.status = 'ACCEPTED_FOR_PROCESSING'
                order by h.created_at, h.holding_package_id
                limit :limit
                """, new MapSqlParameterSource("limit", Math.max(1, limit)), (rs, i) -> new Held(
                TenantId.of(rs.getObject(1, UUID.class)), PackageId.of(rs.getObject(2, UUID.class)),
                PackageId.of(rs.getObject(3, UUID.class))));
    }

    @Override
    public void rememberSourceDocumentId(TenantId tenantId, UUID documentId, String sourceDocumentIdHash) {
        if (sourceDocumentIdHash == null) return;
        jdbc.update("""
                update documents set source_document_id_hash = :hash
                where id = :doc and tenant_id = :tenant and source_document_id_hash is null
                """, new MapSqlParameterSource("tenant", tenantId.value()).addValue("doc", documentId)
                .addValue("hash", sourceDocumentIdHash));
    }

    @Override
    public List<HistoryBatch> history(TenantId tenantId, PackageId packageId) {
        java.util.Map<UUID, List<HistoryFile>> files = new java.util.HashMap<>();
        jdbc.query("""
                select f.batch_id, f.outcome, f.rule, f.document_id, d.version_number, d.replaces_document_id,
                       (select l.id from documents l where l.tenant_id = d.tenant_id and l.package_id = d.package_id
                           and l.lineage_id = d.possible_version_of order by l.version_number desc limit 1) as possible_of
                from case_batch_files f left join documents d on d.id = f.document_id and d.tenant_id = f.tenant_id
                where f.tenant_id = :tenant and f.package_id = :pkg
                order by f.received_at, f.id
                """, params(tenantId, packageId), rs -> {
            String outcome = rs.getString("outcome");
            boolean copy = "SKIPPED_IDENTICAL".equals(outcome);
            files.computeIfAbsent(rs.getObject("batch_id", UUID.class), b -> new java.util.ArrayList<>()).add(new HistoryFile(
                    outcome, rs.getString("rule"), rs.getObject("document_id", UUID.class),
                    copy ? null : (Integer) rs.getObject("version_number"),
                    copy ? null : rs.getObject("replaces_document_id", UUID.class),
                    "POSSIBLE_VERSION".equals(outcome) ? rs.getObject("possible_of", UUID.class) : null));
        });
        return jdbc.query("""
                select id, batch_number, source, received_at, state, earlier_files_deleted from case_batches
                where tenant_id = :tenant and package_id = :pkg order by batch_number
                """, params(tenantId, packageId), (rs, i) -> new HistoryBatch(rs.getInt("batch_number"), rs.getString("source"),
                rs.getTimestamp("received_at").toInstant(), rs.getString("state"), rs.getBoolean("earlier_files_deleted"),
                List.copyOf(files.getOrDefault(rs.getObject("id", UUID.class), List.of()))));
    }

    @Override
    public java.util.Optional<Linked> linkAsVersion(TenantId tenantId, PackageId packageId, UUID documentId) {
        MapSqlParameterSource p = params(tenantId, packageId).addValue("doc", documentId);
        List<UUID> lineage = jdbc.queryForList("""
                select d.possible_version_of from documents d
                where d.id = :doc and d.tenant_id = :tenant and d.package_id = :pkg and d.possible_version_of is not null
                  and not exists (select 1 from documents o where o.tenant_id = d.tenant_id and o.lineage_id = d.id and o.id <> d.id)
                for update
                """, p, UUID.class);
        if (lineage.isEmpty()) return java.util.Optional.empty();
        p.addValue("lineage", lineage.get(0));
        List<Object[]> latest = jdbc.query("""
                select l.id, l.version_number from documents l
                where l.tenant_id = :tenant and l.package_id = :pkg and l.lineage_id = :lineage and l.id <> :doc
                order by l.version_number desc limit 1
                """, p, (rs, i) -> new Object[]{rs.getObject("id", UUID.class), rs.getInt("version_number")});
        if (latest.isEmpty()) return java.util.Optional.empty();
        UUID replaces = (UUID) latest.get(0)[0];
        int version = (Integer) latest.get(0)[1] + 1;
        jdbc.update("""
                update documents set lineage_id = :lineage, version_number = :version, replaces_document_id = :replaces,
                       possible_version_of = null
                where id = :doc and tenant_id = :tenant
                """, p.addValue("version", version).addValue("replaces", replaces));
        jdbc.update("""
                update case_batch_files set outcome = 'NEW_VERSION', rule = 'PERSON'
                where document_id = :doc and tenant_id = :tenant and package_id = :pkg and outcome = 'POSSIBLE_VERSION'
                """, p);
        return java.util.Optional.of(new Linked(documentId, lineage.get(0), version, replaces));
    }

    @Override
    public java.util.Set<PackageId> withNewVersion(TenantId tenantId, java.util.Collection<PackageId> packageIds) {
        if (packageIds == null || packageIds.isEmpty()) return java.util.Set.of();
        List<UUID> ids = packageIds.stream().map(PackageId::value).distinct().toList();
        return java.util.Set.copyOf(jdbc.query("""
                select b.package_id from case_batches b
                where b.tenant_id = :tenant and b.package_id in (:ids)
                  and b.batch_number = (select max(l.batch_number) from case_batches l where l.package_id = b.package_id)
                  and exists (select 1 from case_batch_files f where f.batch_id = b.id and f.outcome = 'NEW_VERSION')
                """, new MapSqlParameterSource("tenant", tenantId.value()).addValue("ids", ids),
                (rs, i) -> PackageId.of(rs.getObject("package_id", UUID.class))));
    }

    @Override
    public void markEarlierFilesDeleted(TenantId tenantId, UUID batchId) {
        jdbc.update("update case_batches set earlier_files_deleted = true where id = :batch and tenant_id = :tenant",
                new MapSqlParameterSource("tenant", tenantId.value()).addValue("batch", batchId));
    }

    @Override
    public void ensureHistory(TenantId tenantId, PackageId packageId) {
        adoptFirstBatch(tenantId, packageId);
        // The API's own document ids, so a later revision naming the same id is that document's next version. Filled
        // here (once per document, at the first arrival that compares against it), not in migration 094: that runs
        // before the intake tables exist on a fresh install.
        jdbc.update("""
                update documents d set source_document_id_hash = encode(sha256(convert_to(e.external_source_document_id, 'UTF8')), 'hex')
                from external_intake_documents e
                where e.received_document_id = d.id and d.package_id = :pkg and d.tenant_id = :tenant
                  and d.source_document_id_hash is null
                """, params(tenantId, packageId));
    }

    @Override
    public Batch openBatch(TenantId tenantId, PackageId packageId, String source, Instant receivedAt) {
        adoptFirstBatch(tenantId, packageId);
        for (int attempt = 0; ; attempt++) {
            UUID id = UUID.randomUUID();
            try {
                Integer number = jdbc.queryForObject("""
                        insert into case_batches (id, tenant_id, package_id, batch_number, source, received_at, export_cycle, state)
                        select :id, :tenant, :pkg, coalesce(max(batch_number), 0) + 1, :source, :at, null, 'RECEIVED'
                        from case_batches where package_id = :pkg
                        returning batch_number
                        """, params(tenantId, packageId).addValue("id", id).addValue("source", source)
                        .addValue("at", Timestamp.from(receivedAt)), Integer.class);
                return new Batch(id, number);
            } catch (DuplicateKeyException race) {
                // Two batches for one case at once: the other took the number; take the next.
                if (attempt >= 4) throw race;
            }
        }
    }

    @Override
    public void recordFile(TenantId tenantId, PackageId packageId, UUID batchId, ReceivedFile file) {
        jdbc.update("""
                insert into case_batch_files (id, tenant_id, package_id, batch_id, sha256, size_bytes, page_count, name_hash,
                                              outcome, rule, document_id, received_at)
                values (:id, :tenant, :pkg, :batch, :sha, :size, :pages, :name, :outcome, :rule, :doc, clock_timestamp())
                """, params(tenantId, packageId).addValue("id", UUID.randomUUID()).addValue("batch", batchId)
                .addValue("sha", file.sha256().toLowerCase(java.util.Locale.ROOT)).addValue("size", file.sizeBytes())
                .addValue("pages", file.pageCount()).addValue("name", file.nameHash()).addValue("outcome", file.outcome().name())
                .addValue("rule", file.rule().name()).addValue("doc", file.documentId()));
    }

    @Override
    public void setVersion(TenantId tenantId, UUID documentId, UUID batchId, DocumentVersionRecognition.Result result,
                           String pdfIdHash, String xmpIdHash, String sourceDocumentIdHash) {
        int updated = jdbc.update("""
                update documents set batch_id = :batch, lineage_id = :lineage, version_number = :version,
                       replaces_document_id = :replaces, possible_version_of = :possible, pdf_id_hash = :pdf,
                       xmp_id_hash = :xmp, source_document_id_hash = :src
                where id = :doc and tenant_id = :tenant
                """, new MapSqlParameterSource("tenant", tenantId.value()).addValue("doc", documentId).addValue("batch", batchId)
                .addValue("lineage", result.lineageId() != null ? result.lineageId() : documentId)
                .addValue("version", Math.max(1, result.versionNumber())).addValue("replaces", result.replacesDocumentId())
                .addValue("possible", result.possibleVersionOf()).addValue("pdf", pdfIdHash).addValue("xmp", xmpIdHash)
                .addValue("src", sourceDocumentIdHash));
        if (updated != 1) throw new IllegalStateException("No such document of this entity");
    }

    @Override
    public int cyclesBeforeCurrentBatch(TenantId tenantId, PackageId packageId) {
        Integer cycles = jdbc.queryForObject("""
                select coalesce(max(b.export_cycle), 0) from case_batches b
                where b.tenant_id = :tenant and b.package_id = :pkg
                  and b.batch_number < (select max(c.batch_number) from case_batches c
                                        where c.tenant_id = :tenant and c.package_id = :pkg
                                          and c.state <> 'NOTHING_NEW')
                """, params(tenantId, packageId), Integer.class);
        return cycles == null ? 0 : cycles;
    }

    @Override
    public java.util.Optional<java.util.Set<UUID>> currentBatchDocuments(TenantId tenantId, PackageId packageId) {
        List<Current> current = current(tenantId, packageId);
        if (current.isEmpty() || current.getFirst().number() <= 1) return java.util.Optional.empty();
        return java.util.Optional.of(java.util.Set.copyOf(jdbc.queryForList("""
                select d.id from documents d
                where d.tenant_id = :tenant and d.package_id = :pkg and d.batch_id = :batch
                """, params(tenantId, packageId).addValue("batch", current.getFirst().id()), UUID.class)));
    }

    @Override
    public List<Version> currentBatchVersions(TenantId tenantId, PackageId packageId) {
        List<Current> current = current(tenantId, packageId);
        if (current.isEmpty() || current.getFirst().number() <= 1) return List.of();
        return jdbc.query("""
                select d.id, coalesce(d.lineage_id, d.id) lineage_id, d.version_number, d.replaces_document_id
                from documents d
                where d.tenant_id = :tenant and d.package_id = :pkg and d.batch_id = :batch
                order by d.id
                """, params(tenantId, packageId).addValue("batch", current.getFirst().id()), (rs, i) -> new Version(
                rs.getObject("id", UUID.class), rs.getObject("lineage_id", UUID.class), rs.getInt("version_number"),
                rs.getObject("replaces_document_id", UUID.class)));
    }

    @Override
    public void currentBatchDelivered(TenantId tenantId, PackageId packageId, int exportCycle) {
        List<Current> current = current(tenantId, packageId);
        if (current.isEmpty()) return; // a case from before batches, or from an intake not yet joined to batches
        jdbc.update("update case_batches set export_cycle = :cycle, state = 'DELIVERED' where id = :id and tenant_id = :tenant",
                new MapSqlParameterSource("tenant", tenantId.value()).addValue("id", current.getFirst().id())
                        .addValue("cycle", exportCycle));
    }

    /**
     * A case made without batches: its documents become batch 1 (as migration 094 did for the cases before it), with the
     * cycles that delivered it, so the next batch is compared against them, numbered 2 and counted from there. Runs once:
     * nothing happens when the case has a batch.
     */
    private void adoptFirstBatch(TenantId tenantId, PackageId packageId) {
        MapSqlParameterSource p = params(tenantId, packageId);
        int adopted = jdbc.update("""
                insert into case_batches (id, tenant_id, package_id, batch_number, source, received_at, export_cycle, state)
                select p.id, p.tenant_id, p.id, 1, 'FIRST', p.created_at, nullif(coalesce(l.successful_export_cycles, 0), 0),
                       case when coalesce(l.successful_export_cycles, 0) > 0 then 'DELIVERED' else 'RECEIVED' end
                from document_packages p
                left join package_lifecycles l on l.package_id = p.id and l.tenant_id = p.tenant_id
                where p.id = :pkg and p.tenant_id = :tenant
                  and not exists (select 1 from case_batches b where b.package_id = :pkg)
                  and exists (select 1 from documents d where d.package_id = :pkg and d.tenant_id = :tenant)
                on conflict do nothing
                """, p);
        if (adopted == 0) return;
        jdbc.update("""
                update documents set batch_id = :pkg, lineage_id = coalesce(lineage_id, id)
                where package_id = :pkg and tenant_id = :tenant and batch_id is null
                """, p);
        jdbc.update("""
                insert into case_batch_files (id, tenant_id, package_id, batch_id, sha256, size_bytes, page_count, name_hash,
                                              outcome, rule, document_id, received_at)
                select d.id, d.tenant_id, d.package_id, :pkg, lower(d.checksum_value), coalesce(d.size_bytes, 0), d.page_count,
                       null, 'NEW_DOCUMENT', 'NONE', d.id, d.created_at
                from documents d
                where d.package_id = :pkg and d.tenant_id = :tenant and d.checksum_value is not null
                  and not exists (select 1 from case_batch_files f where f.document_id = d.id)
                """, p);
    }

    @Override
    public java.util.Optional<BatchState> latestBatch(TenantId tenantId, PackageId packageId) {
        return jdbc.query("""
                select id, batch_number, state from case_batches where tenant_id = :tenant and package_id = :pkg
                order by batch_number desc limit 1
                """, params(tenantId, packageId), (rs, i) -> new BatchState(rs.getObject("id", UUID.class),
                rs.getInt("batch_number"), rs.getString("state"))).stream().findFirst();
    }

    @Override
    public java.util.Set<String> recordedFiles(TenantId tenantId, UUID batchId) {
        return java.util.Set.copyOf(jdbc.queryForList(
                "select sha256 from case_batch_files where tenant_id = :tenant and batch_id = :batch",
                new MapSqlParameterSource("tenant", tenantId.value()).addValue("batch", batchId), String.class));
    }

    @Override
    public void markNothingNew(TenantId tenantId, UUID batchId) {
        jdbc.update("update case_batches set state = 'NOTHING_NEW' where id = :id and tenant_id = :tenant",
                new MapSqlParameterSource("tenant", tenantId.value()).addValue("id", batchId));
    }

    private record Current(UUID id, int number) {}

    private List<Current> current(TenantId tenantId, PackageId packageId) {
        return jdbc.query("""
                select id, batch_number from case_batches where tenant_id = :tenant and package_id = :pkg
                  and state <> 'NOTHING_NEW'
                order by batch_number desc limit 1
                """, params(tenantId, packageId), (rs, i) -> new Current(rs.getObject("id", UUID.class), rs.getInt("batch_number")));
    }

    private static MapSqlParameterSource params(TenantId tenantId, PackageId packageId) {
        return new MapSqlParameterSource("tenant", tenantId.value()).addValue("pkg", packageId.value());
    }
}
