package com.securedoc.platform.api.find;

import com.securedoc.platform.application.find.SearchRecord;
import com.securedoc.platform.application.port.out.TenantRedactionPolicyRepository;
import com.securedoc.platform.domain.business.TenantRedactionPolicy;
import com.securedoc.platform.domain.identity.TenantId;
import com.securedoc.platform.domain.kinds.KindsList;
import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;

import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SearchRecordFromSettingsTest {

    private static final TenantId TENANT = TenantId.of(UUID.randomUUID());

    private static final String BUILD = "0.1.0-SNAPSHOT+2026-12-18T08:00:00Z";

    /** An entity that never saved its policy. */
    private static final TenantRedactionPolicyRepository NO_POLICY = new TenantRedactionPolicyRepository() {
        @Override
        public Optional<TenantRedactionPolicy> findByTenantId(TenantId tenantId) {
            return Optional.empty();
        }

        @Override
        public void save(TenantRedactionPolicy policy) {
            throw new UnsupportedOperationException();
        }
    };

    private static MockEnvironment install() {
        return new MockEnvironment()
                .withProperty("securedoc.ai.base-url", "https://ai.example.test/v1")
                .withProperty("securedoc.ai.model", "made-up-text-model")
                .withProperty("securedoc.ai.vision.model", "made-up-vision-model")
                .withProperty("securedoc.work-folder.path", "C:/work/in")
                .withProperty("securedoc.logging.node-id", "node-a");
    }

    @Test
    void theRecordNamesTheEnginesAndKeepsEachModelOnlyAsAHash() {
        SearchRecord record = new SearchRecordFromSettings(install(), NO_POLICY, BUILD).now(TENANT);
        assertEquals(KindsList.builtIn().version(), record.engines().get("kindsList"));
        assertEquals("vision-prompt-v5", record.engines().get("visionPrompt"));
        assertEquals(SearchRecordFromSettings.modelHash("made-up-text-model"), record.engines().get("textModel"));
        assertTrue(record.engines().get("visionModel").startsWith("sha256:"));
        assertEquals(BUILD, record.engines().get("app"), "the build stands for the rules until they have a version");
        String all = record.enginesJson() + record.settingsJson();
        for (String never : new String[] {"made-up-text-model", "made-up-vision-model", "ai.example.test", "work/in", "work:in",
                "node-a"}) {
            assertFalse(all.contains(never), never + " is never in the record: " + all);
        }
    }

    @Test
    void theRecordHoldsTheEntitysPolicyAndTheInstallsSwitches() {
        SearchRecord record = new SearchRecordFromSettings(install(), NO_POLICY, BUILD).now(TENANT);
        TenantRedactionPolicy defaults = TenantRedactionPolicy.defaults(TENANT);
        assertEquals(defaults.reviewMode().name(), record.settings().get("policy.reviewMode"));
        assertTrue(record.settings().get("policy.kindsOn").contains("SSN"), record.settingsJson());
        assertEquals("default", record.settings().get("policy.changedAt"), "no stored policy: the defaults");
        assertTrue(record.settings().containsKey("install.reading"), "the reader setting is recorded");
        assertTrue(record.settings().containsKey("install.idPagesToPerson"), "the install's switches are recorded");
        for (String left : SearchRecordFromSettings.NOT_RECORDED) {
            assertFalse(record.settings().containsKey("install." + left), left);
        }
    }

    @Test
    void anOddSettingWordIsKeptAsUnreadableAndASlashAsAColon() {
        assertEquals("default:default", SearchRecordFromSettings.word("default/default"));
        assertEquals("unreadable", SearchRecordFromSettings.word("two words"));
        assertEquals("none", SearchRecordFromSettings.modelHash(" "));
        assertEquals("unknown", new SearchRecordFromSettings(install(), NO_POLICY, null).engines().get("app"),
                "a jar without build information");
    }
}
