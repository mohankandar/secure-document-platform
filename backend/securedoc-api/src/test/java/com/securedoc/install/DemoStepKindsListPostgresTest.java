package com.securedoc.install;

import com.documentplatform.setup.SetupCommand;
import com.securedoc.platform.domain.business.RedactionCatalog;
import com.securedoc.platform.domain.finding.EntityType;
import com.securedoc.platform.domain.kinds.KindsList;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Clock;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

/**
 * The demo step writes the demo entity's redaction settings the way the app would for a new entity: from the kinds
 * list's suggested settings while the kinds-list switch is on (its default), and today's defaults when an install sets it
 * off. The step runs in a JVM of its own, where nothing else has set the switch, so each test starts from that state.
 */
@EnabledIfEnvironmentVariable(named = ThrowawayDatabase.URL_VARIABLE, matches = "jdbc:postgresql:.*")
class DemoStepKindsListPostgresTest {

    private static final Path DEMO = DemoStepTest.REPO.resolve("install/demo");

    @TempDir
    Path work;

    private boolean switchBefore;
    private ThrowawayDatabase db;

    @BeforeEach
    void freshJvm() {
        switchBefore = RedactionCatalog.kindsListOn();
        RedactionCatalog.useKindsList(false);
    }

    @AfterEach
    void putBack() throws Exception {
        RedactionCatalog.useKindsList(switchBefore);
        System.clearProperty(KindsList.SWITCH);
        if (db != null) db.close();
    }

    @Test
    void withTheSwitchAtItsDefaultTheDemoEntityStartsFromTheSuggestedSettings() throws Exception {
        Set<String> stored = demoInstall();
        Set<String> suggested = names(kindsWith(true));
        assertNotEquals(names(kindsWith(false)), suggested, "the two settings differ, or this test proves nothing");
        assertEquals(suggested, stored);
    }

    @Test
    void withTheSwitchSetOffTheDemoEntityHasTodaysDefaults() throws Exception {
        System.setProperty(KindsList.SWITCH, "false");
        assertEquals(names(kindsWith(false)), demoInstall());
    }

    /** The kinds a new entity starts with under the switch, leaving the switch as it was. */
    private static Set<EntityType> kindsWith(boolean on) {
        boolean was = RedactionCatalog.kindsListOn();
        RedactionCatalog.useKindsList(on);
        try {
            return EnumSet.copyOf(RedactionCatalog.onByDefault());
        } finally {
            RedactionCatalog.useKindsList(was);
        }
    }

    private static Set<String> names(Set<EntityType> kinds) {
        return kinds.stream().map(Enum::name).collect(Collectors.toCollection(TreeSet::new));
    }

    /** Schema step, setup and the demo step on a new database; the demo entity's switched-on kinds. */
    private Set<String> demoInstall() throws Exception {
        db = ThrowawayDatabase.create("demokinds");
        PrintStream quiet = new PrintStream(new ByteArrayOutputStream(), true, StandardCharsets.UTF_8);
        assertEquals(0, new SchemaStep(quiet, quiet).run(new String[] {"apply"}, db.env(SchemaStep.ENV_PREFIX)));
        assertEquals(0, new SetupCommand(db.env("PLATFORM_SETUP"), Clock.systemUTC(), TestBuild.development()).run(List.of(
                "apply", "--licence", DEMO.resolve("licence-demo.json").toString(),
                "--signin", DEMO.resolve("signin-demo.json").toString(), "--product", "LEXAVAULT",
                "--product-roles", DEMO.resolve("product-roles-development.json").toString(),
                "--config-out", work.resolve("platform-tenant.properties").toString(),
                "--run-log", work.resolve("setup.log").toString(), "--no-customer-keys"), quiet, quiet));
        assertEquals(0, new DemoStep(quiet, quiet, Clock.systemUTC(), TestBuild::development).run(new String[] {"apply"},
                db.env(DemoStep.ENV_PREFIX)));
        JdbcTemplate jdbc = new JdbcTemplate(new DriverManagerDataSource(db.url, db.user, db.password));
        List<UUID> entities = jdbc.queryForList("select distinct tenant_id from tenant_redaction_catalog", UUID.class);
        assertEquals(1, entities.size(), "one demo entity");
        return new TreeSet<>(jdbc.queryForList(
                "select kind_key from tenant_redaction_catalog where tenant_id = ? and enabled", String.class,
                entities.getFirst()));
    }
}
