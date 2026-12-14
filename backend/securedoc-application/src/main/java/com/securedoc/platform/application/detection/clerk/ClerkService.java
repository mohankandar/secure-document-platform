package com.securedoc.platform.application.detection.clerk;

import com.securedoc.platform.application.detection.clerk.ClerkRules.Decision;
import com.securedoc.platform.application.detection.ownlabel.PageWords;
import com.securedoc.platform.application.detection.ownlabel.ValuePlace;
import com.securedoc.platform.application.detection.suspects.SuspectList;
import com.securedoc.platform.application.detection.suspects.SuspectList.Suspect;
import com.securedoc.platform.application.port.out.ClerkPort.Reply;
import com.securedoc.platform.domain.finding.EntityType;
import com.securedoc.platform.domain.finding.Finding;
import com.securedoc.platform.domain.finding.FindingLocation;
import com.securedoc.platform.domain.finding.FindingStatus;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

/**
 * Task 0336 (plan {@code docs/work/0336-clerk-integration-plan.md}): the clerk for one document, apart from jobs and
 * transactions (pure). Two phases, so the model is asked with no database connection held:
 * <ol>
 *   <li>{@link #questions}: the items the product would ask a person about ({@link #asked}), and per page the suspect
 *       list with their ids marked;</li>
 *   <li>{@link #decide}: each item decided by {@link ClerkRules} from its page's reply; {@link #apply} confirms a cover
 *       with the clerk's proof as the rule ({@code AUTO:CLERK_<proof>}). A keep is a hint only: the item stays with a
 *       person (design chat 12 Dec 20:55, after the clerk kept a true SSN in proof round 20261212-231457).</li>
 * </ol>
 * Never touches a finding that is not asked: a confirmed cover, a page to check, a finding with no box or no reason
 * for a person are left as they are, and an item the rules leave with a person is unchanged.
 */
public final class ClerkService {

    /** One asked item: a finding's id, kind and place. */
    public record Item(String findingId, EntityType kind, int page, ValuePlace place) {

        /**
         * The item's place on {@code words}: its box when those words have boxes, its text offsets only on a page read
         * as plain text. The clerk reads the page again, and a different reading gives different text, so offsets from
         * the search's reading can fall on other words (replay 20261213-143055 of ts1w-43: the clerk was asked about
         * "you sign this" instead of the co-owner's SSN). The box is where the value is, whatever reads the page.
         */
        public ValuePlace on(PageWords words) {
            if (place.isBox() || !words.boxesKnown() || place.width() <= 0 || place.height() <= 0) return place;
            return new ValuePlace(-1, -1, place.left(), place.top(), place.width(), place.height(), true);
        }
    }

    /** One page's question: its suspects, the ids asked, and which ids each item covers. */
    public record PageQuestion(int page, List<Suspect> suspects, Set<Integer> asked) {
    }

    /** Counts for the log line, never a value. {@code kept}: the clerk said keep; a hint only, the item stays asked. */
    public record Counts(int asked, int covered, int kept, int person) {
    }

    private static final org.slf4j.Logger log = org.slf4j.LoggerFactory.getLogger(ClerkService.class);

    private ClerkService() {
    }

    /**
     * The findings the product would send to a person: DETECTED, with a box, a reason for a person on their placement,
     * not a page to check, and never one of the final check's or the second check's (the net is never the clerk's).
     */
    public static boolean asked(Finding f) {
        String detector = f.detectorSource() == null ? "" : f.detectorSource().detectorName();
        return f.status() == FindingStatus.DETECTED && f.entityType() != EntityType.UNREAD_PAGE
                && !detector.startsWith("final-check") && !detector.startsWith("second-check")
                && f.location() != null && f.location().hasBoundingBox()
                && f.placement() != null && f.placement().reason() != null && !f.placement().reason().isBlank();
    }

    /** The finding's place on its page: its text offsets when it has them, with its box. */
    public static Item item(Finding f) {
        FindingLocation l = f.location();
        FindingLocation.BoundingBox b = l.boundingBox();
        boolean text = l.endOffset() > l.startOffset();
        ValuePlace place = new ValuePlace(text ? l.startOffset() : -1, text ? l.endOffset() : -1, b.left(), b.top(),
                b.width(), b.height(), !text);
        return new Item(f.id().value().toString(), f.entityType(), l.pageNumber(), place);
    }

    /** Phase 1: per page with an asked item, the suspect list (the items' places added) and the asked ids. */
    public static Map<Integer, PageQuestion> questions(List<Item> items, Map<Integer, PageWords> pages,
                                                       boolean zoneOcrTolerant) {
        Map<Integer, List<Item>> byPage = new TreeMap<>();
        for (Item i : items) byPage.computeIfAbsent(i.page(), p -> new ArrayList<>()).add(i);
        Map<Integer, PageQuestion> out = new LinkedHashMap<>();
        for (var e : byPage.entrySet()) {
            PageWords page = pages.get(e.getKey());
            if (page == null) continue;
            List<Suspect> suspects = SuspectList.of(page, zoneOcrTolerant,
                    e.getValue().stream().map(i -> i.on(page)).toList());
            Set<Integer> asked = new TreeSet<>();
            for (Item i : e.getValue()) {
                for (Suspect s : suspects) if (ClerkRules.overlaps(i.on(page), s.place())) asked.add(s.id());
            }
            if (!asked.isEmpty()) out.put(e.getKey(), new PageQuestion(e.getKey(), suspects, asked));
        }
        return out;
    }

    /** Phase 2: each item's decision, from its page's reply (no reply or not answered: the item stays with a person). */
    public static Map<String, Decision> decide(List<Item> items, Map<Integer, PageWords> pages,
                                               Map<Integer, PageQuestion> questions, Map<Integer, Reply> replies,
                                               Set<EntityType> kindsOn, LocalDate today) {
        Map<String, Decision> out = new LinkedHashMap<>();
        for (Item i : items) {
            PageQuestion q = questions.get(i.page());
            PageWords page = pages.get(i.page());
            if (q == null || page == null) {
                out.put(i.findingId(), new Decision(ClerkRules.Outcome.PERSON, null, "NO_SUSPECT_THERE"));
                continue;
            }
            Reply reply = replies.get(i.page());
            out.put(i.findingId(), ClerkRules.decide(i.kind(), i.on(page), page, q.suspects(),
                    reply != null && reply.answered() ? reply.answers() : null, kindsOn, today));
        }
        return out;
    }

    /**
     * Applies the decisions to the findings given (re-read in the caller's transaction): a cover confirms, only while the
     * finding is still DETECTED. A keep changes nothing (design chat 12 Dec 20:55: the clerk may cover, never keep,
     * until keeps pass their own PoC): the item stays with a person and the keep is logged as a hint
     * ({@code CLERK_KEEP_HINT}, codes only). A person changes nothing.
     */
    public static Counts apply(List<Finding> findings, Map<String, Decision> decisions) {
        int covered = 0, kept = 0, person = 0, asked = 0;
        for (Finding f : findings) {
            Decision d = decisions.get(f.id().value().toString());
            if (d == null) continue;
            asked++;
            if (f.status() != FindingStatus.DETECTED || d.outcome() == ClerkRules.Outcome.PERSON) {
                person++;
                continue;
            }
            if (d.outcome() == ClerkRules.Outcome.COVER) {
                f.confirmAutomatically("CLERK_" + d.why(), "Covered by the clerk with our proof: " + d.why());
                covered++;
            } else {
                log.info("CLERK_KEEP_HINT finding={} kind={} why={}", f.id().value(), f.entityType(), d.why());
                kept++;
            }
        }
        return new Counts(asked, covered, kept, person);
    }
}
