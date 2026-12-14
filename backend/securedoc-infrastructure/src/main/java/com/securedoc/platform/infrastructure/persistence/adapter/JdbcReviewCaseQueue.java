package com.securedoc.platform.infrastructure.persistence.adapter;

import com.securedoc.platform.application.port.out.ReviewCaseQueue;
import com.securedoc.platform.domain.identity.PackageId;
import com.securedoc.platform.domain.identity.TenantId;
import com.securedoc.platform.domain.pipeline.PipelinePriority;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * Task 0186 (with 0158, LV-025): the cases in Review from tables document_packages, case_priorities, documents,
 * findings and case_field_checks, ordered, counted and paged in SQL (indexes of migrations 001, 003 and 011). Counts and ids only,
 * never a value.
 */
@Repository
public class JdbcReviewCaseQueue implements ReviewCaseQueue {

    /** The cases in Review with their place in the Review order; the rank is {@link PipelinePriority#rank()}. */
    private static final String CASES = """
            select p.id, p.created_at, coalesce(cp.priority, 'NORMAL') as priority,
                   case coalesce(cp.priority, 'NORMAL') when 'URGENT' then 1 when 'LOW' then 3 when 'BULK' then 4 else 2 end
                       as rnk,
                   (select count(*) from findings f join documents d on d.id = f.document_id
                     where d.package_id = p.id and f.tenant_id = :tenant and f.status = 'DETECTED'
                       and f.page_number >= 1) as open_findings,
                   exists (select 1 from case_field_checks k
                            where k.tenant_id = :tenant and k.package_id = p.id and k.state = 'HELD'
                              and k.batch_number = (select max(o.batch_number) from case_field_checks o
                                                     where o.package_id = p.id)) as held
            from document_packages p
            left join case_priorities cp on cp.package_id = p.id and cp.tenant_id = p.tenant_id
            where p.tenant_id = :tenant and p.status in ('PENDING_REVIEW', 'IN_REVIEW')
            """;

    private final NamedParameterJdbcTemplate jdbc;

    public JdbcReviewCaseQueue(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = Objects.requireNonNull(jdbc);
    }

    @Override
    public List<ReviewCase> page(TenantId tenantId, Optional<Cursor> after, int limit) {
        Objects.requireNonNull(tenantId);
        Objects.requireNonNull(after);
        if (limit < 1) throw new IllegalArgumentException("limit must be at least 1");
        MapSqlParameterSource params = new MapSqlParameterSource("tenant", tenantId.value()).addValue("limit", limit);
        String sql = "select * from (" + CASES + ") c";
        if (after.isPresent()) {
            sql += " where (c.rnk, c.created_at, c.id) > (:rank, :created, :id)";
            params.addValue("rank", after.get().rank())
                    .addValue("created", Timestamp.from(after.get().createdAt()))
                    .addValue("id", after.get().packageId());
        }
        sql += " order by c.rnk, c.created_at, c.id limit :limit";
        return jdbc.query(sql, params, (rs, n) -> new ReviewCase(PackageId.of(rs.getObject("id", UUID.class)),
                priority(rs.getString("priority")), rs.getTimestamp("created_at").toInstant(),
                rs.getInt("open_findings"), rs.getBoolean("held")));
    }

    @Override
    public Totals totals(TenantId tenantId) {
        Objects.requireNonNull(tenantId);
        return jdbc.queryForObject("select count(*) as cases, coalesce(sum(c.open_findings), 0) as open_findings,"
                        + " count(*) filter (where c.held) as field_checks from (" + CASES + ") c",
                new MapSqlParameterSource("tenant", tenantId.value()),
                (rs, n) -> new Totals(rs.getInt("cases"), rs.getInt("open_findings"), rs.getInt("field_checks")));
    }

    @Override
    public Map<PackageId, Integer> openFindings(TenantId tenantId, Collection<PackageId> packageIds) {
        Objects.requireNonNull(tenantId);
        Map<PackageId, Integer> out = new LinkedHashMap<>();
        if (packageIds == null || packageIds.isEmpty()) return out;
        List<UUID> ids = packageIds.stream().map(PackageId::value).distinct().toList();
        jdbc.query("""
                select d.package_id, count(*) as open_findings
                from findings f
                join documents d on d.id = f.document_id
                join document_packages p on p.id = d.package_id
                where f.tenant_id = :tenant and p.tenant_id = :tenant and d.package_id in (:ids)
                  and p.status in ('PENDING_REVIEW', 'IN_REVIEW') and f.status = 'DETECTED' and f.page_number >= 1
                group by d.package_id
                """, new MapSqlParameterSource("tenant", tenantId.value()).addValue("ids", ids),
                rs -> { out.put(PackageId.of(rs.getObject("package_id", UUID.class)), rs.getInt("open_findings")); });
        return out;
    }

    /** A stored priority; anything unknown reads as Normal, as the SQL rank does. */
    static PipelinePriority priority(String stored) {
        if (stored == null) return PipelinePriority.NORMAL;
        try {
            return PipelinePriority.valueOf(stored);
        } catch (IllegalArgumentException unknown) {
            return PipelinePriority.NORMAL;
        }
    }
}
