package com.securedoc.platform.api.controller;

import com.securedoc.platform.api.security.RequireCapability;
import com.securedoc.platform.api.security.UserCapability;
import com.securedoc.platform.domain.business.RedactionStyle;
import com.securedoc.platform.domain.kinds.KindsList;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Locale;

/**
 * Task 0317 (for C's settings screen, 0322): the kinds list and its presets, read only. The screen draws every kind
 * from this answer, so a kind added to the list appears with its switch without a screen change. An entity's own
 * settings are read and saved through the business-admin configuration, by kind key, as before. No entity data here:
 * the list is the one shipped with this release.
 */
@RestController
@RequestMapping("/api/v1/business-admin")
public class KindsListController {

    /** One kind as the screen shows it. */
    public record KindView(String key, String name, String group, boolean suggested, boolean locked, String whose,
                           List<String> styles, List<String> presets) {
    }

    /** One preset (a regulation pack). */
    public record PresetView(String key, String name, String covers, String notCovered, List<String> kinds,
                             List<String> suggestedKinds) {
    }

    public record KindsListResponse(String listVersion, List<KindView> kinds, List<PresetView> presets) {
    }

    private final KindsList list;

    public KindsListController(KindsList list) {
        this.list = list;
    }

    @GetMapping("/kinds")
    @RequireCapability({UserCapability.TENANT_POLICY_MANAGE, UserCapability.TENANT_IDENTIFIER_MANAGE})
    public ResponseEntity<KindsListResponse> kinds() {
        return ResponseEntity.ok(response(list));
    }

    static KindsListResponse response(KindsList list) {
        List<KindView> kinds = list.kinds().stream().map(k -> new KindView(k.key(), k.name(), k.group(), k.suggested(),
                k.locked(), k.whose().name().toLowerCase(Locale.ROOT), k.styles().stream().map(KindsListController::style)
                .toList(), k.presets())).toList();
        List<PresetView> presets = list.presets().stream().map(p -> new PresetView(p.key(), p.name(), p.covers(),
                p.notCovered(), p.kinds(), p.suggestedKinds())).toList();
        return new KindsListResponse(list.version(), kinds, presets);
    }

    private static String style(RedactionStyle style) {
        return switch (style) {
            case REMOVE_FULLY -> "remove";
            case KEEP_LAST_FOUR -> "last-four";
        };
    }
}
