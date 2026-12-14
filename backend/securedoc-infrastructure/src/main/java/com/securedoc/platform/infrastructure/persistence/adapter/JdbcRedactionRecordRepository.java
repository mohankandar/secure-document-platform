package com.securedoc.platform.infrastructure.persistence.adapter;

import com.securedoc.platform.application.port.out.RedactionRecordRepository;
import com.securedoc.platform.application.record.RedactionRecord;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Timestamp;
import java.util.List;
import java.util.UUID;

/**
 * Task 0294 (migration 109): {@code document_redaction_records}, insert only (on PostgreSQL the app's own user may not
 * change, delete or empty it). Every read carries the entity (tenant).
 */
@Repository
public class JdbcRedactionRecordRepository implements RedactionRecordRepository {

    private static final String COLUMNS = """
            id, tenant_id, package_id, document_id, export_cycle, page_count, file_sha256, file_checksum_algorithm,
            file_size, destination, delivered_at, format_version, body, record_sha256, created_at""";

    private static final RowMapper<RedactionRecord> ROW = (rs, n) -> new RedactionRecord(
            rs.getObject("id", UUID.class), rs.getObject("tenant_id", UUID.class), rs.getObject("package_id", UUID.class),
            rs.getObject("document_id", UUID.class), rs.getInt("export_cycle"),
            (Integer) rs.getObject("page_count"), rs.getString("file_sha256"), rs.getString("file_checksum_algorithm"),
            rs.getLong("file_size"), rs.getString("destination"), rs.getTimestamp("delivered_at").toInstant(),
            rs.getInt("format_version"), rs.getString("body"), rs.getString("record_sha256"),
            rs.getTimestamp("created_at").toInstant());

    private final NamedParameterJdbcTemplate jdbc;

    public JdbcRedactionRecordRepository(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    // Its own transaction: a record that cannot be written never takes the delivery's bookkeeping down with it.
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void add(RedactionRecord r) {
        jdbc.update("insert into document_redaction_records (" + COLUMNS + """
                ) values (:id, :tenant, :package, :document, :cycle, :pages, :checksum, :algorithm, :size, :destination,
                          :deliveredAt, :format, :body, :recordSha, :createdAt)""",
                new MapSqlParameterSource()
                        .addValue("id", r.id()).addValue("tenant", r.tenantId()).addValue("package", r.packageId())
                        .addValue("document", r.documentId()).addValue("cycle", r.exportCycle())
                        .addValue("pages", r.pageCount()).addValue("checksum", r.fileChecksum())
                        .addValue("algorithm", r.fileChecksumAlgorithm()).addValue("size", r.fileSize())
                        .addValue("destination", r.destination())
                        .addValue("deliveredAt", Timestamp.from(r.deliveredAt()))
                        .addValue("format", r.formatVersion()).addValue("body", r.body())
                        .addValue("recordSha", r.recordSha256()).addValue("createdAt", Timestamp.from(r.createdAt())));
    }

    @Override
    public boolean exists(UUID tenantId, UUID documentId, int exportCycle) {
        Boolean found = jdbc.query("""
                        select 1 from document_redaction_records
                        where tenant_id = :tenant and document_id = :document and export_cycle = :cycle""",
                new MapSqlParameterSource().addValue("tenant", tenantId).addValue("document", documentId)
                        .addValue("cycle", exportCycle),
                (org.springframework.jdbc.core.ResultSetExtractor<Boolean>) rs -> rs.next());
        return Boolean.TRUE.equals(found);
    }

    @Override
    public List<RedactionRecord> ofDocument(UUID tenantId, UUID documentId) {
        return jdbc.query("select " + COLUMNS + """
                         from document_redaction_records where tenant_id = :tenant and document_id = :document
                        order by export_cycle desc""",
                new MapSqlParameterSource().addValue("tenant", tenantId).addValue("document", documentId), ROW);
    }

    @Override
    public List<RedactionRecord> ofCase(UUID tenantId, UUID packageId) {
        return jdbc.query("select " + COLUMNS + """
                         from document_redaction_records where tenant_id = :tenant and package_id = :package
                        order by export_cycle desc, document_id""",
                new MapSqlParameterSource().addValue("tenant", tenantId).addValue("package", packageId), ROW);
    }
}
