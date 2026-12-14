package com.securedoc.platform.infrastructure.certificates;

import com.securedoc.platform.application.port.out.SenderCertificateStore;
import com.securedoc.platform.domain.identity.IntegrationConnectionId;
import com.securedoc.platform.domain.identity.TenantId;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/**
 * Task 0309b part 2: the sender certificates a receiving connection accepts, over {@code integration_sender_certificates}
 * and its change history, and the connection's {@code require_sender_certificate} switch (read and written here only,
 * never by the connection's own save, so saving a connection never changes it).
 *
 * <p>Every change runs in one transaction that first locks the connection's row, so two changes to one connection never
 * take the same history number or leave two current certificates.
 */
public final class JdbcSenderCertificateStore implements SenderCertificateStore {

    /** Who made a switch the job did. */
    public static final String BY_JOB = "scheduled-switch";
    private static final int[] THRESHOLDS = {1, 7, 30};
    private static final String COLUMNS = "id, connection_id, tenant_id, state, sha256, valid_from, valid_to, switch_at, "
            + "added_by, added_at, retired_at";

    private final DataSource dataSource;

    public JdbcSenderCertificateStore(DataSource dataSource) {
        this.dataSource = Objects.requireNonNull(dataSource);
    }

    @Override
    public boolean required(TenantId tenant, IntegrationConnectionId connection) {
        return read(c -> {
            try (PreparedStatement ps = c.prepareStatement("select require_sender_certificate from integration_connections "
                    + "where id = ? and tenant_id = ?")) {
                ps.setObject(1, connection.value());
                ps.setObject(2, tenant.value());
                try (ResultSet rs = ps.executeQuery()) {
                    return rs.next() && rs.getBoolean(1);
                }
            }
        });
    }

    @Override
    public boolean setRequired(TenantId tenant, IntegrationConnectionId connection, boolean required, String by, Instant now) {
        return write(c -> {
            Boolean was = lock(c, tenant, connection);
            if (was == null) return false;
            if (was == required) return true;
            try (PreparedStatement ps = c.prepareStatement("update integration_connections set require_sender_certificate = ? "
                    + "where id = ? and tenant_id = ?")) {
                ps.setBoolean(1, required);
                ps.setObject(2, connection.value());
                ps.setObject(3, tenant.value());
                ps.executeUpdate();
            }
            change(c, connection.value(), required ? "REQUIRED" : "NOT_REQUIRED", null, null, by, now);
            return true;
        });
    }

    @Override
    public Set<String> acceptedIfRequired(TenantId tenant, IntegrationConnectionId connection, Instant now) {
        return read(c -> {
            try (PreparedStatement ps = c.prepareStatement("select ic.require_sender_certificate, s.sha256 "
                    + "from integration_connections ic left join integration_sender_certificates s "
                    + "on s.connection_id = ic.id and s.tenant_id = ic.tenant_id "
                    + "and (s.state = 'CURRENT' or (s.state = 'NEXT' and s.switch_at <= ?)) "
                    + "and s.valid_from <= ? and s.valid_to > ? "
                    + "where ic.id = ? and ic.tenant_id = ?")) {
                Timestamp at = Timestamp.from(now);
                ps.setTimestamp(1, at);
                ps.setTimestamp(2, at);
                ps.setTimestamp(3, at);
                ps.setObject(4, connection.value());
                ps.setObject(5, tenant.value());
                Set<String> accepted = new LinkedHashSet<>();
                boolean required = false;
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        required = rs.getBoolean(1);
                        String sha = rs.getString(2);
                        if (sha != null) accepted.add(sha);
                    }
                }
                return required ? Set.copyOf(accepted) : null;
            }
        });
    }

    @Override
    public List<View> list(TenantId tenant, IntegrationConnectionId connection) {
        return read(c -> views(c, "select " + COLUMNS + " from integration_sender_certificates where connection_id = ? "
                + "and tenant_id = ? order by added_at", connection.value(), tenant.value()));
    }

    @Override
    public List<Change> history(TenantId tenant, IntegrationConnectionId connection) {
        return read(c -> {
            try (PreparedStatement ps = c.prepareStatement("select h.version, h.change, h.certificate_id, h.sha256, "
                    + "h.changed_by, h.changed_at from integration_sender_certificate_changes h "
                    + "join integration_connections ic on ic.id = h.connection_id "
                    + "where h.connection_id = ? and ic.tenant_id = ? order by h.version")) {
                ps.setObject(1, connection.value());
                ps.setObject(2, tenant.value());
                List<Change> out = new ArrayList<>();
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        out.add(new Change(rs.getInt(1), rs.getString(2), rs.getObject(3, UUID.class), rs.getString(4),
                                rs.getString(5), rs.getTimestamp(6).toInstant()));
                    }
                }
                return out;
            }
        });
    }

    @Override
    public View add(TenantId tenant, IntegrationConnectionId connection, String sha256, Instant validFrom, Instant validTo,
                    Instant switchAt, String by, Instant now) {
        return write(c -> {
            if (lock(c, tenant, connection) == null) throw new Refused("NOT_FOUND", "No such connection");
            if (!now.isBefore(validTo)) throw new Refused("ENDED", "The certificate has already ended");
            List<View> active = active(c, connection.value());
            if (active.stream().anyMatch(v -> v.sha256().equals(sha256))) {
                throw new Refused("ALREADY_ACCEPTED", "This certificate is already accepted on the connection");
            }
            boolean hasCurrent = active.stream().anyMatch(v -> "CURRENT".equals(v.state()));
            if (active.stream().anyMatch(v -> "NEXT".equals(v.state()))) {
                throw new Refused("NEXT_EXISTS", "Switch to or discard the next certificate first");
            }
            if (hasCurrent && switchAt != null && !switchAt.isAfter(now)) {
                throw new Refused("SWITCH_IN_PAST", "The switch time must be later than now");
            }
            UUID id = UUID.randomUUID();
            String state = hasCurrent ? "NEXT" : "CURRENT";
            try (PreparedStatement ps = c.prepareStatement("insert into integration_sender_certificates (" + COLUMNS
                    + ") values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, null)")) {
                ps.setObject(1, id);
                ps.setObject(2, connection.value());
                ps.setObject(3, tenant.value());
                ps.setString(4, state);
                ps.setString(5, sha256);
                ps.setTimestamp(6, Timestamp.from(validFrom));
                ps.setTimestamp(7, Timestamp.from(validTo));
                ps.setTimestamp(8, hasCurrent && switchAt != null ? Timestamp.from(switchAt) : null);
                ps.setString(9, by);
                ps.setTimestamp(10, Timestamp.from(now));
                ps.executeUpdate();
            }
            change(c, connection.value(), "ADDED", id, sha256, by, now);
            if (hasCurrent && switchAt != null) change(c, connection.value(), "SWITCH_SCHEDULED", id, sha256, by, now);
            return one(c, id);
        });
    }

    @Override
    public View switchNow(TenantId tenant, IntegrationConnectionId connection, String by, Instant now) {
        return write(c -> {
            if (lock(c, tenant, connection) == null) throw new Refused("NOT_FOUND", "No such connection");
            View next = next(c, connection.value());
            return promote(c, next, "SWITCHED", by, now);
        });
    }

    @Override
    public View scheduleSwitch(TenantId tenant, IntegrationConnectionId connection, Instant at, String by, Instant now) {
        return write(c -> {
            if (lock(c, tenant, connection) == null) throw new Refused("NOT_FOUND", "No such connection");
            if (at == null || !at.isAfter(now)) throw new Refused("SWITCH_IN_PAST", "The switch time must be later than now");
            View next = next(c, connection.value());
            try (PreparedStatement ps = c.prepareStatement("update integration_sender_certificates set switch_at = ? where id = ?")) {
                ps.setTimestamp(1, Timestamp.from(at));
                ps.setObject(2, next.id());
                ps.executeUpdate();
            }
            change(c, connection.value(), "SWITCH_SCHEDULED", next.id(), next.sha256(), by, now);
            return one(c, next.id());
        });
    }

    @Override
    public View discardNext(TenantId tenant, IntegrationConnectionId connection, String by, Instant now) {
        return write(c -> {
            if (lock(c, tenant, connection) == null) throw new Refused("NOT_FOUND", "No such connection");
            View next = next(c, connection.value());
            retire(c, next.id(), now);
            change(c, connection.value(), "NEXT_DISCARDED", next.id(), next.sha256(), by, now);
            return one(c, next.id());
        });
    }

    @Override
    public List<View> switchDue(Instant now) {
        List<View> due = read(c -> views(c, "select " + COLUMNS + " from integration_sender_certificates "
                + "where state = 'NEXT' and switch_at <= ?", Timestamp.from(now)));
        List<View> switched = new ArrayList<>();
        for (View v : due) {
            View done = write(c -> {
                Boolean required = lock(c, TenantId.of(v.tenantId()), IntegrationConnectionId.of(v.connectionId()));
                if (required == null) return null;
                View next = active(c, v.connectionId()).stream().filter(a -> "NEXT".equals(a.state())).findFirst().orElse(null);
                // Switched by hand or discarded since it was read: nothing to do.
                if (next == null || !next.id().equals(v.id()) || next.switchAt() == null || next.switchAt().isAfter(now)) return null;
                return promote(c, next, "SWITCHED_AT_TIME", BY_JOB, now);
            });
            if (done != null) switched.add(done);
        }
        return switched;
    }

    @Override
    public List<Expiring> expiring(Instant now) {
        List<View> active = read(c -> views(c, "select " + COLUMNS + " from integration_sender_certificates "
                + "where state in ('CURRENT', 'NEXT') and valid_to <= ?", Timestamp.from(now.plus(Duration.ofDays(30)))));
        List<Expiring> out = new ArrayList<>();
        for (View v : active) {
            boolean expired = !now.isBefore(v.validTo());
            long daysLeft = expired ? 0 : (Duration.between(now, v.validTo()).toSeconds() + 86399) / 86400;
            int threshold = 0;
            if (!expired) {
                for (int t : THRESHOLDS) {
                    if (daysLeft <= t) {
                        threshold = t;
                        break;
                    }
                }
            }
            out.add(new Expiring(v.connectionId(), v.tenantId(), v.state(), v.sha256(), v.validTo(), threshold, daysLeft, expired));
        }
        return out;
    }

    // ---------------------------------------------------------------- inside

    private View promote(Connection c, View next, String kind, String by, Instant now) throws SQLException {
        for (View v : active(c, next.connectionId())) {
            if ("CURRENT".equals(v.state())) retire(c, v.id(), now);
        }
        try (PreparedStatement ps = c.prepareStatement("update integration_sender_certificates set state = 'CURRENT', "
                + "switch_at = null where id = ?")) {
            ps.setObject(1, next.id());
            ps.executeUpdate();
        }
        change(c, next.connectionId(), kind, next.id(), next.sha256(), by, now);
        return one(c, next.id());
    }

    private static void retire(Connection c, UUID id, Instant now) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement("update integration_sender_certificates set state = 'RETIRED', "
                + "switch_at = null, retired_at = ? where id = ?")) {
            ps.setTimestamp(1, Timestamp.from(now));
            ps.setObject(2, id);
            ps.executeUpdate();
        }
    }

    private View next(Connection c, UUID connection) throws SQLException {
        return active(c, connection).stream().filter(v -> "NEXT".equals(v.state())).findFirst()
                .orElseThrow(() -> new Refused("NO_NEXT", "There is no next certificate"));
    }

    private List<View> active(Connection c, UUID connection) throws SQLException {
        return views(c, "select " + COLUMNS + " from integration_sender_certificates where connection_id = ? "
                + "and state in ('CURRENT', 'NEXT')", connection);
    }

    private View one(Connection c, UUID id) throws SQLException {
        return views(c, "select " + COLUMNS + " from integration_sender_certificates where id = ?", id).get(0);
    }

    /** Locks the entity's connection row; its require switch, or null when it is not the entity's. */
    private static Boolean lock(Connection c, TenantId tenant, IntegrationConnectionId connection) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement("select require_sender_certificate from integration_connections "
                + "where id = ? and tenant_id = ? for update")) {
            ps.setObject(1, connection.value());
            ps.setObject(2, tenant.value());
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getBoolean(1) : null;
            }
        }
    }

    private static void change(Connection c, UUID connection, String kind, UUID certificate, String sha256, String by,
                               Instant now) throws SQLException {
        int version;
        try (PreparedStatement ps = c.prepareStatement("select coalesce(max(version), 0) from "
                + "integration_sender_certificate_changes where connection_id = ?")) {
            ps.setObject(1, connection);
            try (ResultSet rs = ps.executeQuery()) {
                rs.next();
                version = rs.getInt(1) + 1;
            }
        }
        try (PreparedStatement ps = c.prepareStatement("insert into integration_sender_certificate_changes "
                + "(connection_id, version, change, certificate_id, sha256, changed_by, changed_at) values (?, ?, ?, ?, ?, ?, ?)")) {
            ps.setObject(1, connection);
            ps.setInt(2, version);
            ps.setString(3, kind);
            ps.setObject(4, certificate);
            ps.setString(5, sha256);
            ps.setString(6, by);
            ps.setTimestamp(7, Timestamp.from(now));
            ps.executeUpdate();
        }
    }

    private static List<View> views(Connection c, String sql, Object... args) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement(sql)) {
            for (int i = 0; i < args.length; i++) ps.setObject(i + 1, args[i]);
            List<View> out = new ArrayList<>();
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    out.add(new View(rs.getObject(1, UUID.class), rs.getObject(2, UUID.class), rs.getObject(3, UUID.class),
                            rs.getString(4), rs.getString(5), instant(rs, 6), instant(rs, 7), instant(rs, 8),
                            rs.getString(9), instant(rs, 10), instant(rs, 11)));
                }
            }
            return out;
        }
    }

    private static Instant instant(ResultSet rs, int column) throws SQLException {
        Timestamp t = rs.getTimestamp(column);
        return t == null ? null : t.toInstant();
    }

    private interface Work<T> {
        T run(Connection c) throws SQLException;
    }

    private <T> T read(Work<T> work) {
        try (Connection c = dataSource.getConnection()) {
            return work.run(c);
        } catch (SQLException e) {
            throw new IllegalStateException("Sender certificates could not be read", e);
        }
    }

    private <T> T write(Work<T> work) {
        try (Connection c = dataSource.getConnection()) {
            boolean auto = c.getAutoCommit();
            c.setAutoCommit(false);
            try {
                T result = work.run(c);
                c.commit();
                return result;
            } catch (SQLException | RuntimeException e) {
                c.rollback();
                throw e;
            } finally {
                c.setAutoCommit(auto);
            }
        } catch (SQLException e) {
            throw new IllegalStateException("Sender certificates could not be changed", e);
        }
    }
}
