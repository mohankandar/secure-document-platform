package com.securedoc.platform.infrastructure.footprint;

import com.securedoc.platform.application.footprint.FootprintEvent;
import com.securedoc.platform.application.port.out.CaseFootprint;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.sql.Timestamp;

/**
 * Task 0311: case_footprint_events through JDBC. The chain columns are left to the database's insert trigger
 * (case_footprint_chain, changelog 114-04), which also keeps the contract lookup up to date. {@link #insert} writes on
 * a connection the caller already holds (the file erasure's own transaction).
 */
@Component
public class JdbcCaseFootprint implements CaseFootprint {
    static final String INSERT = "insert into case_footprint_events (id, tenant_id, occurred_at, package_id, kind, identifier_key,"
            + " identifier_shown, about) values (?, ?, ?, ?, ?, ?, ?, cast(? as jsonb))";
    private static final ObjectMapper JSON = JsonMapper.builder().build();
    private final JdbcTemplate jdbc;

    public JdbcCaseFootprint(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public void record(FootprintEvent e) {
        jdbc.update(INSERT, e.id(), e.tenantId(), Timestamp.from(e.occurredAt()), e.packageId(), e.kind().name(),
                e.identifierKey(), e.identifierShown(), about(e));
    }

    /** The same insert on the caller's own connection and transaction. */
    public static void insert(Connection c, FootprintEvent e) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement(INSERT)) {
            ps.setObject(1, e.id());
            ps.setObject(2, e.tenantId());
            ps.setTimestamp(3, Timestamp.from(e.occurredAt()));
            ps.setObject(4, e.packageId());
            ps.setString(5, e.kind().name());
            ps.setString(6, e.identifierKey());
            ps.setString(7, e.identifierShown());
            ps.setString(8, about(e));
            ps.executeUpdate();
        }
    }

    static String about(FootprintEvent e) {
        return JSON.writeValueAsString(e.about());
    }
}
