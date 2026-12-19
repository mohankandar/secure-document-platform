package com.securedoc.platform.infrastructure.persistence.adapter;

import com.securedoc.platform.application.port.out.DeliveredOriginals;
import com.securedoc.platform.domain.identity.PackageId;
import com.securedoc.platform.domain.identity.TenantId;
import com.securedoc.platform.domain.vo.Checksum;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * An original of the entity with the same SHA-256 in a delivered case ({@code package_lifecycles.last_exported_at} set),
 * by the index {@code idx_documents_tenant_checksum} (changelog 133). Checksums are written as lower-case hex.
 */
@Repository
public class JdbcDeliveredOriginals implements DeliveredOriginals {

    private final NamedParameterJdbcTemplate jdbc;

    public JdbcDeliveredOriginals(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = Objects.requireNonNull(jdbc);
    }

    @Override
    public Optional<PackageId> deliveredCaseHolding(TenantId tenantId, Checksum checksum, PackageId except) {
        if (!"SHA-256".equalsIgnoreCase(checksum.algorithm())) return Optional.empty();
        List<UUID> found = jdbc.queryForList("""
                select d.package_id
                  from documents d
                  join package_lifecycles l on l.package_id = d.package_id and l.tenant_id = d.tenant_id
                 where d.tenant_id = :tenant and d.checksum_value = :checksum
                   and d.checksum_algorithm = 'SHA-256'
                   and d.package_id <> :except
                   and l.last_exported_at is not null
                 order by l.last_exported_at desc
                 limit 1
                """, new MapSqlParameterSource("tenant", tenantId.value())
                        .addValue("checksum", checksum.value().toLowerCase(java.util.Locale.ROOT))
                        .addValue("except", except.value()), UUID.class);
        return found.isEmpty() ? Optional.empty() : Optional.of(PackageId.of(found.get(0)));
    }
}
