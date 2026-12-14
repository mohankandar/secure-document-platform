package com.securedoc.platform.infrastructure.persistence.adapter;

import com.securedoc.platform.application.port.out.EngineProfiles;
import com.securedoc.platform.application.settings.engine.EngineChoice;
import com.securedoc.platform.application.settings.engine.EngineProfile;
import com.securedoc.platform.domain.identity.PackageId;
import com.securedoc.platform.domain.identity.TenantId;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.dao.DuplicateKeyException;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.TreeMap;
import java.util.UUID;

/**
 * Task 0351: {@code engine_profiles} and {@code document_packages.engine_profile_id} (changelog 126). A profile is
 * inserted, never updated or deleted (the database refuses both, 126-02 and the install's rights). The current profile is
 * the one with the highest {@code seq}. Each profile names the one it replaced ({@code replaces_id}, unique, empty
 * included), so the database itself refuses a second change based on the same profile and a second first profile. A choice name this release does not know is kept in the row and left out when
 * read, so an older release reads a newer profile without failing.
 */
@Repository
public class JdbcEngineProfiles implements EngineProfiles {

    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final TypeReference<Map<String, String>> CHOICES = new TypeReference<>() {
    };
    private static final String COLUMNS = "id, choices, created_at, created_by";

    private final NamedParameterJdbcTemplate jdbc;

    public JdbcEngineProfiles(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = Objects.requireNonNull(jdbc);
    }

    @Override
    public Optional<EngineProfile> current() {
        return first(jdbc.query("select " + COLUMNS + " from engine_profiles order by seq desc limit 1",
                new MapSqlParameterSource(), JdbcEngineProfiles::row));
    }

    @Override
    public Optional<EngineProfile> byId(UUID id) {
        return first(jdbc.query("select " + COLUMNS + " from engine_profiles where id = :id",
                new MapSqlParameterSource("id", id), JdbcEngineProfiles::row));
    }

    @Override
    public EngineProfile add(Map<EngineChoice, String> choices, String createdBy, UUID expectedCurrent) {
        Objects.requireNonNull(expectedCurrent, "expectedCurrent");
        UUID newest = current().map(EngineProfile::id).orElse(null);
        if (!expectedCurrent.equals(newest)) throw new StaleProfile();
        try {
            return insert(choices, createdBy, expectedCurrent);
        } catch (DuplicateKeyException savedMeanwhile) {
            throw new StaleProfile();
        }
    }

    @Override
    public EngineProfile firstIfNone(Map<EngineChoice, String> choices) {
        Optional<EngineProfile> current = current();
        if (current.isPresent()) return current.get();
        try {
            return insert(choices, EngineProfile.FROM_INSTALL, null);
        } catch (DuplicateKeyException anotherServerWroteIt) {
            return current().orElseThrow();
        }
    }

    @Override
    public void stampCase(TenantId tenantId, PackageId packageId) {
        jdbc.update("""
                update document_packages
                   set engine_profile_id = (select id from engine_profiles order by seq desc limit 1)
                 where id = :package and tenant_id = :tenant and engine_profile_id is null
                """, new MapSqlParameterSource("tenant", tenantId.value()).addValue("package", packageId.value()));
    }

    @Override
    public Optional<EngineProfile> ofCase(TenantId tenantId, PackageId packageId) {
        return first(jdbc.query("""
                select e.id, e.choices, e.created_at, e.created_by
                  from document_packages p join engine_profiles e on e.id = p.engine_profile_id
                 where p.id = :package and p.tenant_id = :tenant
                """, new MapSqlParameterSource("tenant", tenantId.value()).addValue("package", packageId.value()),
                JdbcEngineProfiles::row));
    }

    private EngineProfile insert(Map<EngineChoice, String> choices, String createdBy, UUID replaces) {
        EngineProfile profile = new EngineProfile(UUID.randomUUID(), choices, Instant.now(), createdBy);
        jdbc.update("""
                insert into engine_profiles (id, replaces_id, choices, created_at, created_by)
                values (:id, :replaces, :choices, :createdAt, :createdBy)
                """, new MapSqlParameterSource("id", profile.id()).addValue("replaces", replaces)
                .addValue("choices", encode(profile.choices()))
                .addValue("createdAt", Timestamp.from(profile.createdAt()))
                .addValue("createdBy", profile.createdBy()));
        return profile;
    }

    /** The choices as JSON by stable name, in name order (the same profile always gives the same text). */
    static String encode(Map<EngineChoice, String> choices) {
        Map<String, String> byName = new TreeMap<>();
        choices.forEach((k, v) -> byName.put(k.key(), v));
        return JSON.writeValueAsString(byName);
    }

    /** The choices this release knows; a name it does not know is left out. */
    static Map<EngineChoice, String> decode(String json) {
        Map<EngineChoice, String> out = new EnumMap<>(EngineChoice.class);
        Map<String, String> byName = JSON.readValue(json, CHOICES);
        byName.forEach((name, value) -> EngineChoice.ofKey(name).ifPresent(c -> out.put(c, value)));
        return out;
    }

    private static EngineProfile row(ResultSet rs, int n) throws SQLException {
        return new EngineProfile(rs.getObject("id", UUID.class), decode(rs.getString("choices")),
                rs.getTimestamp("created_at").toInstant(), rs.getString("created_by"));
    }

    private static Optional<EngineProfile> first(List<EngineProfile> rows) {
        return rows.isEmpty() ? Optional.empty() : Optional.of(rows.get(0));
    }
}
