package com.securedoc.platform.application.detection.kinds;

import com.securedoc.platform.domain.kinds.KindsList;

import java.util.Set;

/**
 * Task 0317: the startup check of the kinds list against the plug-ins the code holds. Every finder and proof name the
 * list uses must be one the code has; otherwise startup is refused (fail closed: a kind is never quietly not looked
 * for). Run with the list's switch on and off, so a broken release of the list is caught either way.
 */
public final class KindsListCheck {

    /** The finders the code holds (design §2 step 3): shapes, the labeller, the AI, the picture reader. */
    public static final Set<String> FINDERS = Set.of("pattern", "labeller", "ai", "picture");

    private KindsListCheck() {
    }

    /** @throws IllegalStateException naming the first kind with a finder or proof the code does not hold */
    public static KindsList verify(KindsList list) {
        return verify(list, com.securedoc.platform.application.detection.ownlabel.LanguagePacks.builtIn());
    }

    /** As above, with the language packs a plug-in's kinds read their page words from. */
    public static KindsList verify(KindsList list, com.securedoc.platform.application.detection.ownlabel.LanguagePacks packs) {
        for (KindsList.Kind kind : list.kinds()) {
            for (String words : concat(kind.pageWords(), kind.notOnPage())) {
                if (packs.list(words).isEmpty()) {
                    throw new IllegalStateException("Kinds list " + list.version() + ": kind " + kind.key()
                            + " names page words " + words + ", which no language pack holds");
                }
            }
            for (String finder : kind.finders()) {
                if (!FINDERS.contains(finder)) {
                    throw new IllegalStateException("Kinds list " + list.version() + ": kind " + kind.key()
                            + " names finder " + finder + ", which this release does not hold");
                }
            }
            for (String proof : kind.proofs()) {
                if (ProofChecks.named(proof).isEmpty()) {
                    throw new IllegalStateException("Kinds list " + list.version() + ": kind " + kind.key()
                            + " names proof " + proof + ", which this release does not hold");
                }
            }
            if (kind.finders().contains("pattern") && kind.shapes().isEmpty()) {
                throw new IllegalStateException("Kinds list " + list.version() + ": kind " + kind.key()
                        + " is found by pattern but has no shapes");
            }
        }
        return list;
    }

    private static java.util.List<String> concat(java.util.List<String> a, java.util.List<String> b) {
        java.util.List<String> all = new java.util.ArrayList<>(a);
        all.addAll(b);
        return all;
    }
}
