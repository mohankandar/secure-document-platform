package com.securedoc.platform.infrastructure.certificates;

import com.documentplatform.integration.IntegrationCode;
import com.documentplatform.integration.credential.CredentialChange;
import com.documentplatform.integration.credential.CredentialSource;
import com.documentplatform.integration.credential.CredentialState;
import com.documentplatform.integration.credential.CredentialStore;
import com.documentplatform.integration.credential.KeystoreRef;
import com.documentplatform.integration.credential.StoredCredential;
import com.documentplatform.integration.store.IntegrationStore;
import com.documentplatform.notifications.secret.SecretRef;
import com.documentplatform.outbound.CertificateInfo;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/**
 * Task 0309 (owner 9 Dec 2026, R2 (a)): platform-core's credential store over LexaVault's own tables
 * ({@code integration_client_certificates}, {@code integration_client_certificate_changes}, changelog 117). Only
 * keystore certificates: LexaVault offers no upload, so a row never holds a sealed key, and one that would is refused.
 *
 * <p>Like the library's own store: a change is saved only when the connection's change number is still the one the
 * caller read; otherwise (or when a second CURRENT or NEXT would appear) {@link IntegrationStore.Conflict}.
 */
public final class JdbcClientCertificateStore implements CredentialStore {

    private static final String COLUMNS = "id, connection_id, tenant_id, product, state, subject, issuer, serial, sha256, "
            + "valid_from, valid_to, keystore_path, keystore_password_ref, keystore_alias, switch_at, added_by, added_at, "
            + "retired_at";

    private final DataSource dataSource;

    public JdbcClientCertificateStore(DataSource dataSource) {
        this.dataSource = Objects.requireNonNull(dataSource, "dataSource");
    }

    @Override
    public List<StoredCredential> list(UUID integrationId) {
        Objects.requireNonNull(integrationId, "integrationId");
        return query("select " + COLUMNS + " from integration_client_certificates where connection_id = ? "
                + "order by added_at, id", integrationId);
    }

    @Override
    public List<StoredCredential> active() {
        return query("select " + COLUMNS + " from integration_client_certificates where state in ('CURRENT', 'NEXT') "
                + "order by connection_id, added_at", null);
    }

    @Override
    public int version(UUID integrationId) {
        try (Connection c = dataSource.getConnection()) {
            return version(c, integrationId);
        } catch (SQLException e) {
            throw failed(e);
        }
    }

    @Override
    public void save(int expectedVersion, CredentialChange change, List<StoredCredential> rows) {
        Objects.requireNonNull(change, "change");
        if (change.version() != expectedVersion + 1) throw new IllegalArgumentException("The change is numbered next");
        for (StoredCredential r : rows) {
            if (r.source() != CredentialSource.KEYSTORE || r.sealed() != null) {
                throw new IllegalArgumentException("LexaVault keeps keystore certificates only, never a sealed key");
            }
            if (!r.integrationId().equals(change.integrationId())) {
                throw new IllegalArgumentException("Every row belongs to the changed connection");
            }
        }
        // Retired rows first, so the one-current / one-next indexes never see two at once.
        List<StoredCredential> ordered = new ArrayList<>(rows);
        ordered.sort(Comparator.comparing((StoredCredential r) -> r.state() != CredentialState.RETIRED));
        try (Connection c = dataSource.getConnection()) {
            boolean auto = c.getAutoCommit();
            c.setAutoCommit(false);
            try {
                if (version(c, change.integrationId()) != expectedVersion) {
                    c.rollback();
                    throw new IntegrationStore.Conflict(IntegrationCode.INT_CREDENTIAL_CONFLICT);
                }
                for (StoredCredential r : ordered) upsert(c, r);
                try (PreparedStatement ps = c.prepareStatement("insert into integration_client_certificate_changes "
                        + "(connection_id, version, change, certificate_id, sha256, changed_by, changed_at) "
                        + "values (?, ?, ?, ?, ?, ?, ?)")) {
                    ps.setObject(1, change.integrationId());
                    ps.setInt(2, change.version());
                    ps.setString(3, change.kind().name());
                    ps.setObject(4, change.credential());
                    ps.setString(5, change.fingerprint());
                    ps.setString(6, change.by());
                    ps.setTimestamp(7, Timestamp.from(change.at()));
                    ps.executeUpdate();
                }
                c.commit();
            } catch (SQLException | RuntimeException e) {
                c.rollback();
                throw e;
            } finally {
                c.setAutoCommit(auto);
            }
        } catch (SQLException e) {
            // A unique index (two changes at once, or a second CURRENT / NEXT): someone else changed it first.
            if ("23505".equals(e.getSQLState())) throw new IntegrationStore.Conflict(IntegrationCode.INT_CREDENTIAL_CONFLICT);
            throw failed(e);
        }
    }

    @Override
    public List<CredentialChange> history(UUID integrationId) {
        List<CredentialChange> out = new ArrayList<>();
        try (Connection c = dataSource.getConnection();
             PreparedStatement ps = c.prepareStatement("select h.version, h.change, h.certificate_id, h.sha256, "
                     + "h.changed_by, h.changed_at, k.tenant_id, k.product from integration_client_certificate_changes h "
                     + "join integration_client_certificates k on k.id = h.certificate_id where h.connection_id = ? "
                     + "order by h.version")) {
            ps.setObject(1, integrationId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    out.add(new CredentialChange(integrationId, rs.getObject(7, UUID.class), rs.getString(8),
                            rs.getInt(1), CredentialChange.Kind.valueOf(rs.getString(2)),
                            rs.getObject(3, UUID.class), rs.getString(4), rs.getString(5),
                            rs.getTimestamp(6).toInstant()));
                }
            }
            return out;
        } catch (SQLException e) {
            throw failed(e);
        }
    }

    // ---------------------------------------------------------------- inside

    private static int version(Connection c, UUID integrationId) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement(
                "select coalesce(max(version), 0) from integration_client_certificate_changes where connection_id = ?")) {
            ps.setObject(1, integrationId);
            try (ResultSet rs = ps.executeQuery()) {
                rs.next();
                return rs.getInt(1);
            }
        }
    }

    private static void upsert(Connection c, StoredCredential r) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement("update integration_client_certificates set state = ?, "
                + "subject = ?, issuer = ?, serial = ?, sha256 = ?, valid_from = ?, valid_to = ?, switch_at = ?, "
                + "retired_at = ? where id = ? and state <> 'RETIRED'")) {
            ps.setString(1, r.state().name());
            ps.setString(2, r.info().subject());
            ps.setString(3, r.info().issuer());
            ps.setString(4, r.info().serial());
            ps.setString(5, r.info().sha256());
            ps.setTimestamp(6, Timestamp.from(r.info().validFrom()));
            ps.setTimestamp(7, Timestamp.from(r.info().validTo()));
            ps.setTimestamp(8, ts(r.switchAt()));
            ps.setTimestamp(9, ts(r.retiredAt()));
            ps.setObject(10, r.id());
            if (ps.executeUpdate() == 1) return;
        }
        if (exists(c, r.id())) {
            // A retired certificate never changes (the library's rule).
            throw new IntegrationStore.Conflict(IntegrationCode.INT_CREDENTIAL_CONFLICT);
        }
        try (PreparedStatement ps = c.prepareStatement("insert into integration_client_certificates (" + COLUMNS
                + ") values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)")) {
            KeystoreRef k = r.keystore();
            ps.setObject(1, r.id());
            ps.setObject(2, r.integrationId());
            ps.setObject(3, r.entity());
            ps.setString(4, r.product());
            ps.setString(5, r.state().name());
            ps.setString(6, r.info().subject());
            ps.setString(7, r.info().issuer());
            ps.setString(8, r.info().serial());
            ps.setString(9, r.info().sha256());
            ps.setTimestamp(10, Timestamp.from(r.info().validFrom()));
            ps.setTimestamp(11, Timestamp.from(r.info().validTo()));
            ps.setString(12, k.path());
            ps.setString(13, k.password().value());
            ps.setString(14, k.alias());
            ps.setTimestamp(15, ts(r.switchAt()));
            ps.setString(16, r.addedBy());
            ps.setTimestamp(17, Timestamp.from(r.addedAt()));
            ps.setTimestamp(18, ts(r.retiredAt()));
            ps.executeUpdate();
        }
    }

    private static boolean exists(Connection c, UUID id) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement("select 1 from integration_client_certificates where id = ?")) {
            ps.setObject(1, id);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next();
            }
        }
    }

    private List<StoredCredential> query(String sql, UUID integrationId) {
        List<StoredCredential> out = new ArrayList<>();
        try (Connection c = dataSource.getConnection(); PreparedStatement ps = c.prepareStatement(sql)) {
            if (integrationId != null) ps.setObject(1, integrationId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) out.add(row(rs));
            }
            return out;
        } catch (SQLException e) {
            throw failed(e);
        }
    }

    private static StoredCredential row(ResultSet rs) throws SQLException {
        KeystoreRef k = new KeystoreRef(rs.getString("keystore_path"), SecretRef.of(rs.getString("keystore_password_ref")),
                rs.getString("keystore_alias"));
        return new StoredCredential(rs.getObject("id", UUID.class), rs.getObject("connection_id", UUID.class),
                rs.getObject("tenant_id", UUID.class), rs.getString("product"),
                CredentialState.valueOf(rs.getString("state")), CredentialSource.KEYSTORE,
                new CertificateInfo(rs.getString("subject"), rs.getString("issuer"), rs.getString("serial"),
                        rs.getString("sha256"), rs.getTimestamp("valid_from").toInstant(),
                        rs.getTimestamp("valid_to").toInstant()),
                null, k, instant(rs.getTimestamp("switch_at")), rs.getString("added_by"),
                rs.getTimestamp("added_at").toInstant(), instant(rs.getTimestamp("retired_at")));
    }

    private static Timestamp ts(Instant i) {
        return i == null ? null : Timestamp.from(i);
    }

    private static Instant instant(Timestamp t) {
        return t == null ? null : t.toInstant();
    }

    private static IllegalStateException failed(SQLException e) {
        // SQL state only: the statement's values are not repeated.
        return new IllegalStateException("Client certificate store: the database refused the request (SQL state "
                + e.getSQLState() + ")");
    }
}
