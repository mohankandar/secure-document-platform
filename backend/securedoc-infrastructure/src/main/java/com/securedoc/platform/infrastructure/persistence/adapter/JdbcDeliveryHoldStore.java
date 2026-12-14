package com.securedoc.platform.infrastructure.persistence.adapter;

import com.securedoc.platform.application.lifecycle.hold.DeliveryHold;
import com.securedoc.platform.application.lifecycle.hold.DeliveryHoldStore;
import com.securedoc.platform.domain.identity.TenantId;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/**
 * Task 0361 part 2 (migration 128): {@code delivery_holds}. One row per hold; lifting writes {@code lifted_at} and
 * {@code lifted_by}, nothing is deleted. Codes and ids only. A failure to read throws, so the hold rule holds everything
 * (fail closed, {@code DeliveryHoldService}).
 */
@Repository
public class JdbcDeliveryHoldStore implements DeliveryHoldStore {

    private final NamedParameterJdbcTemplate jdbc;

    public JdbcDeliveryHoldStore(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = Objects.requireNonNull(jdbc);
    }

    @Override
    public List<DeliveryHold> active() {
        return jdbc.query("""
                select id, scope, tenant_id, engine_key, engine_value, investigation_id, set_at, set_by
                from delivery_holds where lifted_at is null order by set_at, id""", new MapSqlParameterSource(),
                (rs, n) -> new DeliveryHold(rs.getObject("id", UUID.class),
                        DeliveryHold.Scope.valueOf(rs.getString("scope")),
                        rs.getObject("tenant_id", UUID.class) == null ? null
                                : TenantId.of(rs.getObject("tenant_id", UUID.class)),
                        rs.getString("engine_key"), rs.getString("engine_value"),
                        rs.getObject("investigation_id", UUID.class),
                        rs.getTimestamp("set_at").toInstant(), rs.getString("set_by")));
    }

    @Override
    public void add(DeliveryHold hold) {
        jdbc.update("""
                insert into delivery_holds (id, scope, tenant_id, engine_key, engine_value, investigation_id, set_by, set_at)
                values (:id, :scope, :tenant, :key, :value, :investigation, :by, :at)""",
                new MapSqlParameterSource().addValue("id", hold.id()).addValue("scope", hold.scope().name())
                        .addValue("tenant", hold.tenantId() == null ? null : hold.tenantId().value())
                        .addValue("key", hold.engineKey()).addValue("value", hold.engineValue())
                        .addValue("investigation", hold.investigation()).addValue("by", hold.setBy())
                        .addValue("at", Timestamp.from(hold.setAt())));
    }

    @Override
    public boolean lift(UUID id, Instant liftedAt, String liftedBy) {
        return jdbc.update("""
                update delivery_holds set lifted_at = :at, lifted_by = :by
                where id = :id and lifted_at is null""",
                new MapSqlParameterSource().addValue("id", id).addValue("at", Timestamp.from(liftedAt))
                        .addValue("by", Objects.requireNonNull(liftedBy))) == 1;
    }
}
