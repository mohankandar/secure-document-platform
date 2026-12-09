package com.securedoc.platform.api.controller;

import com.securedoc.platform.api.security.RequireCapability;
import com.securedoc.platform.api.security.UserCapability;
import com.securedoc.platform.domain.business.RedactionCatalog;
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
 * the list is the one shipped with this release. Names, "what it finds" and group names come from the language pack
 * (English for now; other languages when their packs carry them).
 */
@RestController
@RequestMapping("/api/v1/business-admin")
public class KindsListController {

    /** One kind as the screen shows it. */
    public record KindView(String key, String name, String finds, String group, boolean suggested, boolean locked,
                           String whose, List<String> styles, List<String> presets) {
    }

    /** A group of kinds, in the order its first kind appears. */
    public record GroupView(String key, String name) {
    }

    /** One preset (a regulation pack). */
    public record PresetView(String key, String name, String covers, String notCovered, List<String> kinds,
                             List<String> suggestedKinds) {
    }

    public record KindsListResponse(String listVersion, List<KindView> kinds, List<GroupView> groups,
                                    List<PresetView> presets) {
    }

    private final KindsList list;
    private final com.securedoc.platform.application.detection.ownlabel.LanguagePacks packs;

    @org.springframework.beans.factory.annotation.Autowired
    public KindsListController(KindsList list) {
        this(list, com.securedoc.platform.application.detection.ownlabel.LanguagePacks.builtIn());
    }

    /** Task 0317 (plug-in): a list and language packs of the caller's (a plug-in's kinds and language). */
    public KindsListController(KindsList list, com.securedoc.platform.application.detection.ownlabel.LanguagePacks packs) {
        this.list = list;
        this.packs = packs;
    }

    @GetMapping("/kinds")
    @RequireCapability({UserCapability.TENANT_POLICY_MANAGE, UserCapability.TENANT_IDENTIFIER_MANAGE})
    public ResponseEntity<KindsListResponse> kinds(
            @org.springframework.web.bind.annotation.RequestParam(name = "language", required = false) String language) {
        return ResponseEntity.ok(response(list, packs, language));
    }

    static KindsListResponse response(KindsList list) {
        return response(list, com.securedoc.platform.application.detection.ownlabel.LanguagePacks.builtIn(), "en");
    }

    /** Names, "finds" and group names in {@code language}, else English, else the list's own name. */
    static KindsListResponse response(KindsList list,
                                      com.securedoc.platform.application.detection.ownlabel.LanguagePacks packs,
                                      String language) {
        // Task 0317: a kind of the list with no code constant is found and saved only with the switch on; off, not shown.
        List<KindView> kinds = list.kinds().stream().filter(k -> k.builtIn().isPresent() || RedactionCatalog.kindsListOn())
                .map(k -> new KindView(k.key(),
                packs.text("kind." + k.key() + ".name", language).orElse(k.name()),
                packs.text("kind." + k.key() + ".finds", language).orElse(""), k.group(), k.suggested(),
                // Task 0317: with the kinds-list switch on nothing is locked (owner 9 Dec 16:14).
                k.locked() && !RedactionCatalog.kindsListOn(), k.whose().name().toLowerCase(Locale.ROOT), k.styles().stream().map(KindsListController::style)
                .toList(), k.presets())).toList();
        List<GroupView> groups = kinds.stream().map(KindView::group).distinct()
                .map(g -> new GroupView(g, packs.text("group." + g + ".name", language).orElse(g))).toList();
        List<PresetView> presets = list.presets().stream().map(p -> new PresetView(p.key(), p.name(), p.covers(),
                p.notCovered(), p.kinds(), p.suggestedKinds())).toList();
        return new KindsListResponse(list.version(), kinds, groups, presets);
    }

    private static String style(RedactionStyle style) {
        return switch (style) {
            case REMOVE_FULLY -> "remove";
            case KEEP_LAST_FOUR -> "last-four";
        };
    }
}
