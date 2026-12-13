package com.securedoc.platform.application.detection.clerk;

import com.securedoc.platform.application.detection.ownlabel.DateRole;
import com.securedoc.platform.application.detection.ownlabel.OwnLabelRule;
import com.securedoc.platform.application.detection.ownlabel.PageWord;
import com.securedoc.platform.application.detection.ownlabel.PageWords;
import com.securedoc.platform.application.detection.ownlabel.ValuePlace;
import com.securedoc.platform.application.detection.ownlabel.ValueShape;
import com.securedoc.platform.application.detection.suspects.SuspectList;
import com.securedoc.platform.application.detection.suspects.SuspectList.Suspect;
import com.securedoc.platform.domain.finding.EntityType;

import java.time.LocalDate;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Task 0336 (role: clerk; plan {@code docs/work/0336-clerk-integration-plan.md}, rules of PoC 0329d with the design
 * chat's 12 Dec 10:12 rule). Decides one item the product would ask a person about, from the clerk's answers for its
 * suspects. The clerk's answer only chooses which proof to try; our own rules decide:
 * <ul>
 *   <li><b>cover</b>: the clerk names a sensitive kind; the value's own shape decides the kind first ({@link
 *       OwnLabelRule#kindOfValue}: a 9xx number is an ITIN); that kind is switched on; and its own label is beside the
 *       value ({@link OwnLabelRule#evaluate} covers; a date of birth with another date role never), or, for a zone
 *       field, the zone's check digits passed. A check digit alone, with no label, never proves.</li>
 *   <li><b>keep</b>: the clerk says not sensitive (or names a kind that is no sensitive kind), no sensitive kind's own
 *       label or zone is at the value, and there is positive proof: another label claims it, it is already masked, or
 *       it is a date with a role other than birth. A 4-digit group of a longer number is never kept on its own.</li>
 *   <li>otherwise a <b>person</b>, as before, with the reason.</li>
 * </ul>
 * Never clears a page, never removes a cover: it only decides the item it is given.
 */
public final class ClerkRules {

    public enum Outcome { COVER, KEEP, PERSON }

    /** The clerk's answer for one suspect id: the kind word as written, and its quoted reason. */
    public record Answer(int id, String kind, String reason) {
        @Override
        public String toString() {
            return "Answer[" + id + " " + kind + "]";
        }
    }

    /** What happens to the item, and why (a proof or a reason code; never a value). */
    public record Decision(Outcome outcome, EntityType kind, String why) {
    }

    /** The sensitive kinds whose own label at a value refuses a keep (0329's list). */
    static final List<EntityType> SENSITIVE = List.of(EntityType.SSN, EntityType.ITIN, EntityType.DATE_OF_BIRTH,
            EntityType.CREDIT_CARD_NUMBER, EntityType.CREDIT_SCORE, EntityType.CVV, EntityType.PIN,
            EntityType.BANK_ROUTING_NUMBER, EntityType.BANK_ACCOUNT_NUMBER, EntityType.DRIVERS_LICENSE_NUMBER,
            EntityType.PASSPORT_NUMBER, EntityType.NATIONAL_ID_NUMBER);

    static final double MATCH_SHARE = 0.5;

    private ClerkRules() {
    }

    /**
     * @param itemKind the kind the product asks about (null: unknown)
     * @param place    the item's place on the page
     * @param all      the page's suspect list
     * @param answers  the clerk's answers by suspect id; null when there is no usable answer for the page
     * @param kindsOn  the kinds switched on for the entity
     */
    public static Decision decide(EntityType itemKind, ValuePlace place, PageWords page, List<Suspect> all,
                                  Map<Integer, Answer> answers, Set<EntityType> kindsOn, LocalDate today) {
        List<Suspect> mine = all.stream().filter(s -> overlaps(place, s.place())).toList();
        if (mine.isEmpty()) return person("NO_SUSPECT_THERE");
        if (answers == null) return person("NO_ANSWER");
        EntityType named = null;
        boolean allNotSensitive = true;
        for (Suspect s : mine) {
            Answer a = answers.get(s.id());
            if (a == null) return person("NOT_ANSWERED");
            String word = a.kind() == null ? "" : a.kind().toLowerCase(Locale.ROOT);
            if (word.contains("unreadable")) return person("UNREADABLE");
            if (word.contains("not_sensitive") || word.contains("not sensitive")) continue;
            EntityType k = kindOf(word);
            // 13 Dec (design chat 15:00, keep trial): a kind word that is no sensitive kind counts as not sensitive only
            // when it names a known non-sensitive thing (a reference, a confirmation, a file number, ...). Any other word,
            // "TIN" before it was learnt, "date", "number", goes to a person (fail closed).
            if (k == null && !notSensitiveThing(word, kindsOn)) return person("KIND_NOT_RECOGNISED");
            if (k == null) continue;
            allNotSensitive = false;
            if (named == null) named = k;
        }
        EntityType zoneKind = mine.stream().map(Suspect::zoneKind).filter(z -> z != null).findFirst().orElse(null);
        if (named != null) {
            EntityType byShape = OwnLabelRule.kindOfValue(named, textAt(page, place));
            if (byShape != null) named = byShape;
            if (!kindsOn.contains(named)) return new Decision(Outcome.PERSON, named, "KIND_OFF");
            String proof = proof(named, place, zoneKind, page, today);
            return proof == null ? new Decision(Outcome.PERSON, named, "NO_PROOF")
                    : new Decision(Outcome.COVER, named, proof);
        }
        if (!allNotSensitive) return person("KIND_NOT_COVERED");
        String keep = notSensitiveProof(itemKind, place, zoneKind, page, all, today);
        return keep == null ? person("KEEP_NO_PROOF") : new Decision(Outcome.KEEP, itemKind, keep);
    }

    /** Our proof that the value at this place is of this kind; null when there is none. */
    static String proof(EntityType kind, ValuePlace place, EntityType zoneKind, PageWords page, LocalDate today) {
        if (zoneKind != null) {
            boolean same = zoneKind == kind || isZoneNumber(zoneKind) && isZoneNumber(kind);
            return same ? "ZONE_CHECK" : null;
        }
        if (page.wordsAt(place).isEmpty()) return null;
        if (kind == EntityType.DATE_OF_BIRTH && DateRole.hasRole(page, place)) return null;
        return OwnLabelRule.evaluate(kind, page, place, today).covers() ? "OWN_LABEL" : null;
    }

    /** Positive proof that the value is not sensitive; null when there is none. */
    static String notSensitiveProof(EntityType itemKind, ValuePlace place, EntityType zoneKind, PageWords page,
                                    List<Suspect> all, LocalDate today) {
        List<PageWord> at = page.wordsAt(place);
        if (at.isEmpty()) return null;
        if (pieceOfALongerNumber(place, at, page, all)) return null;
        for (EntityType k : SENSITIVE) if (proof(k, place, zoneKind, page, today) != null) return null;
        String text = textAt(page, place);
        for (EntityType k : itemKind != null ? List.of(itemKind) : SENSITIVE) {
            if (OwnLabelRule.shapeOf(k, text, today) == ValueShape.MASKED) return "MASKED";
            if (OwnLabelRule.otherLabel(k, page, place, today) != null) return "OTHER_LABEL";
            if (k == EntityType.DATE_OF_BIRTH && DateRole.hasRole(page, place)) return "DATE_ROLE";
        }
        return null;
    }

    /**
     * A 4-digit group is never kept on its own: a suspect at it holds more digits (the whole number), or a digit group
     * stands right beside it on its row.
     */
    static boolean pieceOfALongerNumber(ValuePlace place, List<PageWord> at, PageWords page, List<Suspect> all) {
        int d = digits(String.join("", at.stream().map(PageWord::text).toList()));
        for (Suspect s : all) {
            if (overlaps(place, s.place()) && digits(s.text()) > d) return true;
        }
        PageWord first = at.get(0), last = at.get(at.size() - 1);
        for (PageWord w : page.words()) {
            if (at.contains(w) || Math.abs(w.top() - first.top()) > first.height() / 2) continue;
            double gapLeft = first.left() - w.right(), gapRight = w.left() - last.right();
            boolean beside = gapLeft >= 0 && gapLeft < first.height() * 1.5 || gapRight >= 0 && gapRight < first.height() * 1.5;
            if (beside && w.text().replaceAll("[-\\s]", "").matches("\\d{2,}")) return true;
        }
        return false;
    }

    /** The clerk's kind word as a sensitive kind; null for "not sensitive" and for kinds that are none. */
    public static EntityType kindOf(String word) {
        String k = word == null ? "" : word.toLowerCase(Locale.ROOT).replaceAll("[^a-z]", "");
        List<String> words = words(word);
        if (k.contains("notsensitive")) return null;
        if (k.contains("itin")) return EntityType.ITIN;
        // 13 Dec (fs1w-43): "TIN", "soc. sec. #", "SS No." name a taxpayer number; "EIN" an employer's.
        if (words.contains("ein") || k.contains("employeridentification")) return EntityType.EIN;
        if (k.matches(".*(ssn|socialsecurity|socsec|taxpayer|taxid|taxidentification).*") || words.contains("tin")
                || words.contains("ss") && (words.contains("no") || words.contains("number") || word.contains("#"))) {
            return EntityType.SSN;
        }
        if (k.matches(".*(birth|dob).*")) return EntityType.DATE_OF_BIRTH;
        if (k.matches(".*(driver|licen).*")) return EntityType.DRIVERS_LICENSE_NUMBER;
        if (k.contains("passport")) return EntityType.PASSPORT_NUMBER;
        if (k.matches(".*(nationalid|national|idnumber).*")) return EntityType.NATIONAL_ID_NUMBER;
        if (k.matches(".*(routing|aba).*")) return EntityType.BANK_ROUTING_NUMBER;
        if (k.matches(".*(securitycode|cvv|cvc|cid).*")) return EntityType.CVV;
        if (k.contains("card")) return EntityType.CREDIT_CARD_NUMBER;
        if (k.matches(".*(account|iban).*")) return EntityType.BANK_ACCOUNT_NUMBER;
        if (k.contains("score")) return EntityType.CREDIT_SCORE;
        if (k.equals("pin")) return EntityType.PIN;
        // C's second look (13 Dec 15:47): a medical record number names the catalog's kind.
        if (k.matches(".*(medicalrecord|mrn|patientid).*")) return EntityType.MEDICAL_RECORD;
        return null;
    }

    /** The kind word's words, lower case, letters only. */
    private static List<String> words(String word) {
        if (word == null) return List.of();
        return java.util.Arrays.stream(word.toLowerCase(Locale.ROOT).split("[^a-z]+")).filter(w -> !w.isEmpty()).toList();
    }

    /** 13 Dec: the words of a non-sensitive thing the clerk may name instead of "not_sensitive". */
    static final java.util.Set<String> NOT_SENSITIVE_THINGS = java.util.Set.of("reference", "ref", "confirmation",
            "file", "member", "membership", "batch", "merchant", "statement", "application", "order", "invoice", "policy",
            "loan", "contract", "reservation", "booking", "case", "ticket", "tracking", "customer", "service", "phone",
            "telephone", "fax", "zip", "postal", "expiration", "expiry", "amount", "total", "receipt", "transaction",
            "folio", "serial", "model", "terminal", "approval", "store", "check", "cheque", "claim", "unit",
            "lot", "parcel", "escrow", "closing", "plan", "group", "page", "year");

    /**
     * C's second look (13 Dec 15:47): keep words that name a kind of our own catalog, or its close neighbour, count as
     * non-sensitive only while the entity has that kind off (a phone number is a keep only where phones are not covered).
     */
    static final java.util.Map<String, EntityType> KEEP_ONLY_WHILE_OFF = java.util.Map.ofEntries(
            java.util.Map.entry("phone", EntityType.PHONE_NUMBER), java.util.Map.entry("telephone", EntityType.PHONE_NUMBER),
            java.util.Map.entry("fax", EntityType.PHONE_NUMBER), java.util.Map.entry("zip", EntityType.ADDRESS),
            java.util.Map.entry("postal", EntityType.ADDRESS), java.util.Map.entry("member", EntityType.MEDICAL_RECORD),
            java.util.Map.entry("membership", EntityType.MEDICAL_RECORD), java.util.Map.entry("plan", EntityType.MEDICAL_RECORD),
            java.util.Map.entry("group", EntityType.MEDICAL_RECORD), java.util.Map.entry("claim", EntityType.MEDICAL_RECORD),
            java.util.Map.entry("policy", EntityType.MEDICAL_RECORD));

    /**
     * 13 Dec: the clerk's kind word names a known non-sensitive thing (and no sensitive kind, which is asked first). A word
     * that keeps only while its kind is off keeps nothing when the entity's kinds are unknown (C's second look 16:30:
     * unknown settings go to a person).
     */
    static boolean notSensitiveThing(String word, Set<EntityType> kindsOn) {
        return words(word).stream().anyMatch(w -> NOT_SENSITIVE_THINGS.contains(w)
                && (!KEEP_ONLY_WHILE_OFF.containsKey(w)
                    || (kindsOn != null && !kindsOn.contains(KEEP_ONLY_WHILE_OFF.get(w)))));
    }

    /** Text offsets when both places have them, else boxes: half of either inside the other. */
    static boolean overlaps(ValuePlace a, ValuePlace b) {
        if (!a.isBox() && a.start() >= 0 && b.start() >= 0) {
            int inter = Math.max(0, Math.min(a.end(), b.end()) - Math.max(a.start(), b.start()));
            return inter >= MATCH_SHARE * (a.end() - a.start()) || inter >= MATCH_SHARE * (b.end() - b.start());
        }
        return SuspectList.share(a, b) >= MATCH_SHARE || SuspectList.share(b, a) >= MATCH_SHARE;
    }

    private static boolean isZoneNumber(EntityType k) {
        return k == EntityType.PASSPORT_NUMBER || k == EntityType.NATIONAL_ID_NUMBER;
    }

    static String textAt(PageWords page, ValuePlace place) {
        if (!place.isBox() && place.start() >= 0 && place.end() <= page.text().length()) {
            return page.text().substring(place.start(), place.end());
        }
        return String.join(" ", page.wordsAt(place).stream().map(PageWord::text).toList());
    }

    private static int digits(String s) {
        return (int) s.chars().filter(Character::isDigit).count();
    }

    private static Decision person(String why) {
        return new Decision(Outcome.PERSON, null, why);
    }
}
