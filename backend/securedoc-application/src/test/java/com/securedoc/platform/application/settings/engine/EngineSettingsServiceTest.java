package com.securedoc.platform.application.settings.engine;

import com.securedoc.platform.application.exception.PersonFacingStateException;
import com.securedoc.platform.application.exception.ValidationException;
import com.securedoc.platform.application.port.out.EngineProfiles;
import com.securedoc.platform.domain.identity.PackageId;
import com.securedoc.platform.domain.identity.TenantId;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Task 0351: the rules of a change to the engine settings; anything not clearly allowed is refused, nothing written. */
class EngineSettingsServiceTest {

    /** Profiles in memory, as the database keeps them: added only, the newest current. */
    static final class Memory implements EngineProfiles {
        final List<EngineProfile> rows = new ArrayList<>();

        @Override
        public Optional<EngineProfile> current() {
            return rows.isEmpty() ? Optional.empty() : Optional.of(rows.get(rows.size() - 1));
        }

        @Override
        public Optional<EngineProfile> byId(UUID id) {
            return rows.stream().filter(p -> p.id().equals(id)).findFirst();
        }

        @Override
        public EngineProfile add(Map<EngineChoice, String> choices, String createdBy, UUID expectedCurrent) {
            if (!current().map(EngineProfile::id).orElseThrow().equals(expectedCurrent)) throw new StaleProfile();
            EngineProfile p = new EngineProfile(UUID.randomUUID(), choices, Instant.now(), createdBy);
            rows.add(p);
            return p;
        }

        @Override
        public EngineProfile firstIfNone(Map<EngineChoice, String> choices) {
            if (rows.isEmpty()) rows.add(new EngineProfile(UUID.randomUUID(), choices, Instant.now(),
                    EngineProfile.FROM_INSTALL));
            return current().orElseThrow();
        }

        @Override
        public void stampCase(TenantId tenantId, PackageId packageId) {
        }

        @Override
        public Optional<EngineProfile> ofCase(TenantId tenantId, PackageId packageId) {
            return Optional.empty();
        }
    }

    private final Memory profiles = new Memory();
    private final AtomicBoolean testLicence = new AtomicBoolean(false);
    private Optional<List<String>> models = Optional.of(List.of("text-a", "text-b"));
    private final EngineSettingsService service = new EngineSettingsService(profiles,
            choice -> choice.isModel() ? models : Optional.empty(), testLicence::get);

    private UUID first() {
        return profiles.firstIfNone(InstallEngineChoices.of(name -> name.equals("securedoc.ai.model") ? "text-a" : null))
                .id();
    }

    @Test
    void aChangeWritesANewProfileAndNamesWhatItMoved() {
        UUID first = first();
        var saved = service.change(Map.of("clerk", "on", "text-ai-model", "text-b", "docling", "off"), first, "actor-1");
        assertEquals(2, profiles.rows.size());
        assertEquals("actor-1", saved.profile().createdBy());
        assertEquals(EngineChoice.ON, saved.profile().value(EngineChoice.CLERK));
        assertEquals("text-b", saved.profile().value(EngineChoice.TEXT_AI_MODEL));
        assertEquals(List.of(new EngineSettingsService.Moved(EngineChoice.TEXT_AI_MODEL, "text-a", "text-b"),
                        new EngineSettingsService.Moved(EngineChoice.CLERK, "off", "on")),
                saved.moved().stream().sorted(java.util.Comparator.comparing(m -> m.choice().ordinal())).toList(),
                "docling was off already: not moved");
        assertEquals(EngineChoice.FULL_READ, saved.profile().value(EngineChoice.MANAGER_REREAD), "the others are kept");
    }

    @Test
    void eachRefusalWritesNothing() {
        UUID first = first();
        List<Map<String, String>> refused = List.of(
                Map.of("not-a-setting", "x"),
                Map.of("clerk", "maybe"),
                Map.of("scan-reader", "another-reader"),
                Map.of("sideways-reader", "another-reader"),
                Map.of("manager-reread", "flagged-items"),
                Map.of("manager-reread", "off"),
                Map.of("text-ai-model", "not-on-the-server"),
                Map.of("clerk", "off"));
        for (Map<String, String> change : refused) {
            assertThrows(ValidationException.class, () -> service.change(change, first, "actor"), change.toString());
        }
        assertThrows(ValidationException.class, () -> service.change(Map.of(), first, "actor"));
        assertThrows(ValidationException.class, () -> service.change(Map.of("clerk", "on"), null, "actor"));
        assertEquals(1, profiles.rows.size(), "nothing written");
    }

    @Test
    void theManagerMayBeOffOnlyUnderALicenceForTests() {
        UUID first = first();
        assertThrows(ValidationException.class, () -> service.change(Map.of("manager-reread", "off"), first, "a"));
        testLicence.set(true);
        assertEquals(EngineChoice.OFF, service.change(Map.of("manager-reread", "off"), first, "a").profile()
                .value(EngineChoice.MANAGER_REREAD));
    }

    @Test
    void aModelCannotBeChosenWhileItsServerDoesNotAnswer() {
        UUID first = first();
        models = Optional.empty();
        assertThrows(ValidationException.class, () -> service.change(Map.of("text-ai-model", "text-b"), first, "a"));
        var row = service.view().rows().stream().filter(r -> r.choice() == EngineChoice.TEXT_AI_MODEL).findFirst()
                .orElseThrow();
        assertFalse(row.changeable());
        assertTrue(row.offered().isEmpty());
    }

    @Test
    void aChangeBasedOnAnOldProfileIsRefused() {
        UUID first = first();
        service.change(Map.of("clerk", "on"), first, "a");
        assertThrows(PersonFacingStateException.class, () -> service.change(Map.of("docling", "on"), first, "b"));
        assertEquals(2, profiles.rows.size());
    }

    @Test
    void thePageOffersOnlyWhatMayBeChosenNow() {
        first();
        var rows = service.view().rows();
        assertEquals(EngineChoice.values().length, rows.size());
        var manager = rows.stream().filter(r -> r.choice() == EngineChoice.MANAGER_REREAD).findFirst().orElseThrow();
        assertEquals(List.of(EngineChoice.FULL_READ), manager.offered(),
                "Flagged items not yet; off only under a licence for tests");
        var reader = rows.stream().filter(r -> r.choice() == EngineChoice.SCAN_READER).findFirst().orElseThrow();
        assertFalse(reader.changeable());
        testLicence.set(true);
        assertEquals(List.of(EngineChoice.FULL_READ, EngineChoice.OFF), service.view().rows().stream()
                .filter(r -> r.choice() == EngineChoice.MANAGER_REREAD).findFirst().orElseThrow().offered());
    }

    @Test
    void beforeTheFirstProfileNothingCanBeChanged() {
        assertThrows(PersonFacingStateException.class, service::view);
        assertThrows(PersonFacingStateException.class,
                () -> service.change(Map.of("clerk", "on"), UUID.randomUUID(), "a"));
    }
}
