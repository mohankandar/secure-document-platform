package com.securedoc.platform.infrastructure.pipeline;

import com.securedoc.platform.infrastructure.storage.JdbcProcessingStorageConfigurationRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.jdbc.core.JdbcTemplate;

import java.time.Instant;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** Task 0125: a server that stops cleanly takes away only its own row; the others still count. */
@EnabledIfEnvironmentVariable(named = "LEXAVAULT_TEST_PG_URL", matches = "jdbc:postgresql:.*")
class ProcessingStorageNodesPostgresTest {

    @Test
    void aServerThatStopsCleanlyNoLongerCountsAndTheOthersStill() throws Exception {
        try (PostgresTestDatabase db = PostgresTestDatabase.migrated("storagenodes")) {
            JdbcTemplate jdbc = db.jdbc().getJdbcTemplate();
            JdbcProcessingStorageConfigurationRepository nodes = new JdbcProcessingStorageConfigurationRepository(jdbc);
            Instant now = Instant.now();
            UUID first = UUID.randomUUID();
            UUID again = UUID.randomUUID();
            UUID other = UUID.randomUUID();
            nodes.heartbeatNode("APP-01", first, now);
            nodes.heartbeatNode("APP-01", again, now);   // the same server started again
            nodes.heartbeatNode("APP-02", other, now);
            assertEquals(3, nodes.countActiveNodes(now.minusSeconds(30)));

            nodes.removeNode("APP-01", first);
            assertEquals(2, nodes.countActiveNodes(now.minusSeconds(30)));
            assertEquals(1, jdbc.queryForObject("select count(*) from processing_storage_nodes where node_id = 'APP-01'", Integer.class));
            nodes.removeNode("APP-01", first);           // twice changes nothing
            assertEquals(2, nodes.countActiveNodes(now.minusSeconds(30)));
        }
    }
}
