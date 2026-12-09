package com.securedoc.platform.infrastructure.persistence.adapter;

import com.securedoc.platform.application.port.out.CaseKindsListVersion;
import com.securedoc.platform.domain.identity.PackageId;
import com.securedoc.platform.domain.identity.TenantId;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Objects;
import java.util.Optional;

/** Task 0317: {@code document_packages.kinds_list_version} (changelog 119), the kinds list that searched a case. */
@Repository
public class JdbcCaseKindsListVersion implements CaseKindsListVersion {

    private final NamedParameterJdbcTemplate jdbc;

    public JdbcCaseKindsListVersion(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = Objects.requireNonNull(jdbc);
    }

    @Override
    public void record(TenantId tenantId, PackageId packageId, String version) {
        jdbc.update("""
                update document_packages set kinds_list_version = :version
                 where id = :package and tenant_id = :tenant
                   and kinds_list_version is distinct from :version
                """, params(tenantId, packageId).addValue("version", version));
    }

    @Override
    public Optional<String> of(TenantId tenantId, PackageId packageId) {
        List<String> found = jdbc.queryForList("""
                select kinds_list_version from document_packages where id = :package and tenant_id = :tenant
                """, params(tenantId, packageId), String.class);
        return found.isEmpty() ? Optional.empty() : Optional.ofNullable(found.get(0));
    }

    private static MapSqlParameterSource params(TenantId tenantId, PackageId packageId) {
        return new MapSqlParameterSource("tenant", tenantId.value()).addValue("package", packageId.value());
    }
}
