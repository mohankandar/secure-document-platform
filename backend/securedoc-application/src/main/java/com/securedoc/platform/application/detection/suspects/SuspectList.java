package com.securedoc.platform.application.detection.suspects;

import com.securedoc.platform.application.detection.ownlabel.MrzZone;
import com.securedoc.platform.application.detection.ownlabel.PageWord;
import com.securedoc.platform.application.detection.ownlabel.PageWords;
import com.securedoc.platform.application.detection.ownlabel.ValuePlace;
import com.securedoc.platform.domain.finding.EntityType;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.regex.Pattern;

/**
 * Task 0336 (role: suspect-list writer; plan {@code docs/work/0336-clerk-integration-plan.md}, from PoC 0329d): every
 * place on a page that could hold a number or a date worth asking about, so the clerk is asked about a page item by
 * item and a finding is always matched to one. Three sources, merged by place (a later one overlapping an earlier one
 * by 0.3 of either's area joins it):
 * <ol>
 *   <li>every field of a confirmed machine-readable zone ({@link MrzZone}), with the zone's kind;</li>
 *   <li>runs of 1-4 words on one row, every word with a digit and at least 4 digits in all, or a date shape;
 *       longest first, so the whole value is the suspect and its groups join it;</li>
 *   <li>every placed finding of the round, so no asked item is without a suspect.</li>
 * </ol>
 * Ids are given in reading order (top, then left), from 1. Nothing here decides anything.
 */
public final class SuspectList {

    /** One place to ask about. {@code text} is what the page text holds there (it may be a value: never logged). */
    public record Suspect(int id, ValuePlace place, String text, Source source, EntityType zoneKind) {
        @Override
        public String toString() {
            return "Suspect[" + id + " " + source + (zoneKind == null ? "" : " " + zoneKind) + "]";
        }
    }

    public enum Source { ZONE, RUN, FINDING }

    static final double JOIN_SHARE = 0.3;
    static final int MAX_RUN_WORDS = 4;
    static final int MIN_DIGITS = 4;
    static final Pattern DATE = Pattern.compile(
            "^(\\d{1,2})[/.\\- ](\\d{1,2})[/.\\- ](\\d{2}|\\d{4})$|^(\\d{4})[/.\\-](\\d{1,2})[/.\\-](\\d{1,2})$"
                    + "|^[A-Za-z]{3,9}\\.? \\d{1,2},? \\d{4}$|^\\d{1,2} [A-Za-z]{3,9}\\.? \\d{4}$");

    private SuspectList() {
    }

    /**
     * @param page            the page's words with their places
     * @param zoneOcrTolerant read the zone as the zone check does ({@code MrzCheckSetting}'s OCR-tolerant setting)
     * @param placed          the round's placed findings on this page
     */
    public static List<Suspect> of(PageWords page, boolean zoneOcrTolerant, List<ValuePlace> placed) {
        List<Draft> drafts = new ArrayList<>();
        for (MrzZone.Zone zone : MrzZone.find(page.text(), zoneOcrTolerant)) {
            List<MrzZone.Field> fields = new ArrayList<>();
            if (zone.number() != null) fields.add(zone.number());
            if (zone.birth() != null) fields.add(zone.birth());
            fields.addAll(zone.personal());
            for (MrzZone.Field f : fields) {
                ValuePlace at = zoneFieldPlace(page, f);
                if (at != null) add(drafts, at, f.value(), Source.ZONE, f.kind());
            }
        }
        for (Run run : runs(page)) add(drafts, run.place, run.text, Source.RUN, null);
        for (ValuePlace p : placed == null ? List.<ValuePlace>of() : placed) {
            // A finding's place is its words' place on this page (offsets and box), when it has words here.
            List<PageWord> at = page.wordsAt(p);
            add(drafts, at.isEmpty() ? p : union(at), textAt(page, p), Source.FINDING, null);
        }
        drafts.sort(Comparator.comparingDouble((Draft d) -> d.place.top()).thenComparingDouble(d -> d.place.left()));
        List<Suspect> out = new ArrayList<>(drafts.size());
        for (Draft d : drafts) out.add(new Suspect(out.size() + 1, d.place, d.text, d.source, d.zoneKind));
        return List.copyOf(out);
    }

    /** The share of {@code a}'s area that lies inside {@code b}. */
    public static double share(ValuePlace a, ValuePlace b) {
        double ix = Math.max(0, Math.min(a.left() + a.width(), b.left() + b.width()) - Math.max(a.left(), b.left()));
        double iy = Math.max(0, Math.min(a.top() + a.height(), b.top() + b.height()) - Math.max(a.top(), b.top()));
        double area = a.width() * a.height();
        return area > 0 ? ix * iy / area : 0;
    }

    private static final class Draft {
        final ValuePlace place;
        final String text;
        Source source;
        EntityType zoneKind;

        Draft(ValuePlace place, String text, Source source, EntityType zoneKind) {
            this.place = place;
            this.text = text;
            this.source = source;
            this.zoneKind = zoneKind;
        }
    }

    private record Run(ValuePlace place, String text, int length) {
    }

    private static void add(List<Draft> drafts, ValuePlace place, String text, Source source, EntityType zoneKind) {
        for (Draft d : drafts) {
            if (share(d.place, place) >= JOIN_SHARE || share(place, d.place) >= JOIN_SHARE
                    || sameCharacters(d.place, place)) return;
        }
        drafts.add(new Draft(place, text, source, zoneKind));
    }

    /** Both places hold text offsets into this page and share at least {@link #JOIN_SHARE} of either's characters. */
    static boolean sameCharacters(ValuePlace a, ValuePlace b) {
        if (a.start() < 0 || b.start() < 0 || a.end() <= a.start() || b.end() <= b.start()) return false;
        int inter = Math.max(0, Math.min(a.end(), b.end()) - Math.max(a.start(), b.start()));
        return inter >= JOIN_SHARE * (a.end() - a.start()) || inter >= JOIN_SHARE * (b.end() - b.start());
    }

    /** Every qualifying run on one row, longest (in characters) first. */
    static List<Run> runs(PageWords page) {
        List<PageWord> ws = page.words();
        List<Run> out = new ArrayList<>();
        for (int i = 0; i < ws.size(); i++) {
            for (int n = 1; n <= MAX_RUN_WORDS && i + n <= ws.size(); n++) {
                List<PageWord> run = ws.subList(i, i + n);
                PageWord first = run.get(0), last = run.get(n - 1);
                if (n > 1 && Math.abs(last.top() - first.top()) > first.height() / 2) break;
                String text = page.text().substring(first.start(), last.end()).replace('\n', ' ');
                String bare = text.replaceAll("[,;:]+$", "");
                // A number run is made of digit groups only (a card's four groups), so it never joins two values
                // through a word between them; a date in words is its own shape.
                boolean number = digits(bare) >= MIN_DIGITS && run.stream().allMatch(PageWord::hasDigit);
                if (number || DATE.matcher(bare).matches()) {
                    out.add(new Run(union(run), bare, bare.length()));
                }
            }
        }
        out.sort(Comparator.comparingInt(Run::length).reversed());
        return out;
    }

    /** A zone field's place: its words, or its share of one long zone word by character position. */
    static ValuePlace zoneFieldPlace(PageWords page, MrzZone.Field f) {
        List<PageWord> at = page.wordsAt(ValuePlace.ofText(f.start(), f.end()));
        if (at.isEmpty()) return null;
        PageWord w = at.get(0);
        if (at.size() == 1 && w.end() > w.start()) {
            double per = w.width() / (w.end() - w.start());
            return new ValuePlace(f.start(), f.end(), w.left() + per * (f.start() - w.start()), w.top(),
                    per * (f.end() - f.start()), w.height(), true);
        }
        ValuePlace u = union(at);
        return new ValuePlace(f.start(), f.end(), u.left(), u.top(), u.width(), u.height(), true);
    }

    static String textAt(PageWords page, ValuePlace place) {
        List<PageWord> at = page.wordsAt(place);
        if (at.isEmpty()) return "";
        return page.text().substring(at.get(0).start(), at.get(at.size() - 1).end()).replace('\n', ' ');
    }

    static ValuePlace union(List<PageWord> ws) {
        double l = Double.MAX_VALUE, t = Double.MAX_VALUE, r = -Double.MAX_VALUE, b = -Double.MAX_VALUE;
        int start = Integer.MAX_VALUE, end = 0;
        for (PageWord w : ws) {
            l = Math.min(l, w.left());
            t = Math.min(t, w.top());
            r = Math.max(r, w.right());
            b = Math.max(b, w.bottom());
            start = Math.min(start, w.start());
            end = Math.max(end, w.end());
        }
        return new ValuePlace(start, end, l, t, r - l, b - t, true);
    }

    static int digits(String s) {
        return (int) s.chars().filter(Character::isDigit).count();
    }
}
