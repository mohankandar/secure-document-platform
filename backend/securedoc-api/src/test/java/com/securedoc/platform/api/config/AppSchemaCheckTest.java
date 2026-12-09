package com.securedoc.platform.api.config;

import com.securedoc.platform.api.config.AppSchemaCompatibility.ChangeSetKey;
import liquibase.integration.spring.SpringLiquibase;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.core.io.ClassPathResource;
import org.springframework.mock.env.MockEnvironment;

import javax.sql.DataSource;
import java.sql.SQLException;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/** Task 0276: the start check's switch, its fail-closed refusals and this release's changelog. */
class AppSchemaCheckTest {

    @SuppressWarnings("unchecked")
    private static <T> ObjectProvider<T> provider(T value) {
        ObjectProvider<T> p = mock(ObjectProvider.class);
        when(p.getIfAvailable()).thenReturn(value);
        return p;
    }

    @Test
    void onByDefaultAsShipped() throws Exception {
        Object value = new YamlPropertySourceLoader().load("application.yml", new ClassPathResource("application.yml"))
                .getFirst().getProperty("securedoc.schema.app-check");
        assertEquals("${SECUREDOC_SCHEMA_APP_CHECK:true}", String.valueOf(value));
    }

    @Test
    void offReadsNothing() {
        DataSource db = mock(DataSource.class);
        new AppSchemaCheck(new MockEnvironment().withProperty("securedoc.schema.app-check", "false"), provider(db),
                provider((SpringLiquibase) null)).afterPropertiesSet();
        verifyNoInteractions(db);
    }

    @Test
    void onAndTheHistoryUnreadableTheAppDoesNotStart() throws SQLException {
        DataSource db = mock(DataSource.class);
        when(db.getConnection()).thenThrow(new SQLException("permission denied", "42501"));
        AppSchemaCheck.Refused refused = assertThrows(AppSchemaCheck.Refused.class, () ->
                new AppSchemaCheck(new MockEnvironment(), provider(db), provider((SpringLiquibase) null)).afterPropertiesSet());
        assertEquals("APP_SCHEMA_UNREADABLE", refused.code());
        assertTrue(refused.getMessage().contains("42501") && refused.getMessage().contains("--runtime-user"), refused.getMessage());
    }

    @Test
    void thisReleasesChangelogIsReadWithEveryChangesetOnce() {
        List<ChangeSetKey> release = AppSchemaCheck.release();
        assertTrue(release.size() > 90, "changesets " + release.size());
        Set<String> keys = new HashSet<>();
        for (ChangeSetKey c : release) {
            assertTrue(keys.add(c.key()), "twice: " + c.key());
            assertTrue(!AppSchemaCompatibility.RETIRED_FILES.contains(AppSchemaCompatibility.fileName(c.file())),
                    "a retired file is still in the release: " + c.file());
        }
    }

    @Test
    void theRefusalsCarryTheirCodes() {
        List<ChangeSetKey> release = List.of(new ChangeSetKey("001-01", "lexavault", "db/changelog/001-a.xml", ""));
        assertEquals("APP_SCHEMA_OLDER", assertThrows(AppSchemaCheck.Refused.class,
                () -> AppSchemaCheck.check(release, List.of())).code());
        assertEquals("APP_SCHEMA_NEWER", assertThrows(AppSchemaCheck.Refused.class, () -> AppSchemaCheck.check(release, List.of(
                new ChangeSetKey("001-01", "lexavault", "db/changelog/001-a.xml", null),
                new ChangeSetKey("002-01", "lexavault", "db/changelog/002-b.xml", null)))).code());
        AppSchemaCheck.check(release, List.of(
                new ChangeSetKey("001-01", "lexavault", "db/changelog/001-a.xml", null),
                new ChangeSetKey("002-01", "lexavault", "db/changelog/002-b.xml", "expand")));
    }

    /** Task 0284: a release lacking only its contract step starts with the switch on, and refuses as before with it off. */
    @Test
    void contractPendingStartsWithTheSwitchOnAndRefusesWithItOff() {
        List<ChangeSetKey> release = List.of(new ChangeSetKey("001-01", "lexavault", "db/changelog/001-a.xml", ""),
                new ChangeSetKey("002-01", "lexavault", "db/changelog/002-drop.xml", "contract"));
        List<ChangeSetKey> database = List.of(new ChangeSetKey("001-01", "lexavault", "db/changelog/001-a.xml", null));
        AppSchemaCheck.check(release, database, true);
        AppSchemaCheck.check(release, database);
        assertEquals("APP_SCHEMA_OLDER", assertThrows(AppSchemaCheck.Refused.class,
                () -> AppSchemaCheck.check(release, database, false)).code());
        assertEquals(AppSchemaCompatibility.Verdict.OLDER, AppSchemaCheck.verdict(release, database, false).verdict());
        assertEquals(AppSchemaCompatibility.Verdict.OLDER_CONTRACT_PENDING,
                AppSchemaCheck.verdict(release, database, true).verdict());
    }

    @Test
    void theSwitchIsReadFromTheEnvironmentDefaultOn() {
        assertTrue(AppSchemaCheck.contractPendingAllowed(new org.springframework.mock.env.MockEnvironment()));
        assertTrue(!AppSchemaCheck.contractPendingAllowed(new org.springframework.mock.env.MockEnvironment()
                .withProperty("securedoc.schema.contract-pending", "false")));
    }
}
