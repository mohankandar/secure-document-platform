package com.securedoc.platform.api.controller;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import com.securedoc.platform.api.security.RequireCapability;
import com.securedoc.platform.api.security.UserCapability;
import com.securedoc.platform.domain.kinds.KindsList;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Task 0317: the read-only kinds list for C's settings screen (0322). */
class Task0317KindsListControllerTest {

    @Test
    void theAnswerCarriesTheVersionEveryKindAndEveryPresetInTheListsOrder() throws Exception {
        KindsList list = KindsList.builtIn();
        JsonNode json = new ObjectMapper().valueToTree(new KindsListController(list).kinds(null).getBody());

        assertEquals(list.version(), json.get("listVersion").asText());
        assertEquals(list.kinds().stream().filter(k -> k.builtIn().isPresent()).count(), json.get("kinds").size(),
                "switch off: a kind with no code constant (card expiry) is not shown");
        JsonNode ssn = json.get("kinds").get(0);
        assertEquals("SSN", ssn.get("key").asText());
        assertEquals("Social Security Number", ssn.get("name").asText());
        assertEquals("identity", ssn.get("group").asText());
        assertTrue(ssn.get("suggested").asBoolean());
        assertFalse(ssn.get("locked").asBoolean());
        assertEquals("person", ssn.get("whose").asText());
        assertEquals("[\"remove\",\"last-four\"]", ssn.get("styles").toString());
        assertEquals("[\"GLBA\",\"HIPAA\",\"FRCP_5_2\"]", ssn.get("presets").toString());

        JsonNode pci = json.get("presets").get(1);
        assertEquals("PCI_DSS", pci.get("key").asText());
        assertEquals("[\"CREDIT_CARD_NUMBER\",\"CVV\",\"PIN\"]", pci.get("kinds").toString());
        assertEquals(List.of("listVersion", "kinds", "groups", "presets"), fieldNames(json));
        assertEquals(List.of("key", "name", "finds", "group", "suggested", "locked", "whose", "styles", "presets"),
                fieldNames(ssn));
        for (JsonNode kind : json.get("kinds")) {
            assertFalse(kind.get("finds").asText().isBlank(), kind.get("key").asText() + " says what it finds");
        }
        assertEquals("identity", json.get("groups").get(0).get("key").asText());
        assertEquals("Identity numbers", json.get("groups").get(0).get("name").asText());
        for (JsonNode group : json.get("groups")) {
            assertFalse(group.get("name").asText().equals(group.get("key").asText()), group + " has a name");
        }
        assertEquals(List.of("key", "name", "covers", "notCovered", "kinds", "suggestedKinds"), fieldNames(pci));
    }

    @Test
    void withTheKindsListSwitchOnNothingIsShownLocked() {
        KindsList list = KindsList.builtIn();
        try {
            com.securedoc.platform.domain.business.RedactionCatalog.useKindsList(false);
            assertTrue(KindsListController.response(list).kinds().stream()
                    .anyMatch(KindsListController.KindView::locked), "today: card, CVV, PIN locked");
            com.securedoc.platform.domain.business.RedactionCatalog.useKindsList(true);
            assertTrue(KindsListController.response(list).kinds().stream().noneMatch(KindsListController.KindView::locked),
                    "owner 16:14: nothing is locked");
        } finally {
            com.securedoc.platform.domain.business.RedactionCatalog.useKindsList(false);
        }
    }

    @Test
    void theAnswerIsForAnEntitysPolicyManagersOnly() throws Exception {
        RequireCapability required = KindsListController.class.getMethod("kinds", String.class).getAnnotation(RequireCapability.class);
        assertEquals(List.of(UserCapability.TENANT_POLICY_MANAGE, UserCapability.TENANT_IDENTIFIER_MANAGE),
                List.of(required.value()));
    }

    private static List<String> fieldNames(JsonNode node) {
        List<String> names = new java.util.ArrayList<>();
        node.properties().forEach(e -> names.add(e.getKey()));
        return names;
    }
}
