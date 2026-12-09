package com.securedoc.platform.application.detection.ownlabel;

import com.securedoc.platform.domain.finding.EntityType;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Task 0162 (owner decision D4): the label phrases, one table for every reader. A label is a whole phrase of words
 * ("credit score", "account no.", "date of birth", "born"), never a word that merely contains one ("score" alone, "sign"
 * in "design"). Words are compared lower case, without the marks around them, a trailing "#" ignored
 * ("Acct#" = "acct"). {@link #OTHER} holds labels of something else, which rule a number out.
 */
final class KindLabels {

    /** A label phrase and the kinds it names (empty: the label of something else). */
    record Phrase(List<String> words, Set<EntityType> kinds) {
        /**
         * Task 0178 (v6d-03): OCR's readings of a card's small bold "DL" ({@link #MISREAD_ONLY}). They are ordinary words
         * too (a street's "Pl", Place), so they label a value only before it on its row or after an ID card's field code,
         * never from the row above, a column header, after the value or the page before.
         */
        boolean misreadOnly() {
            return MISREAD_ONLY.contains(words);
        }

        /** The kind to report: {@code wanted} when the phrase names it, else its first kind, else null. */
        EntityType kindFor(EntityType wanted) {
            if (kinds.contains(wanted)) return wanted;
            return kinds.isEmpty() ? null : kinds.iterator().next();
        }
    }

    /**
     * Words that may stand between a label and its value ("SSN No.: …", "born on …", "SSN ending in …",
     * "SSN (last four only) …"). Marks alone (":", "-", "…") normalise to the empty word.
     */
    static final Set<String> FILLER = Set.of("", "no", "number", "num", "nr", "nbr", "is", "on", "was", "ending", "in",
            "last", "four", "4", "digits", "digit", "only", "the", "of", "el", "de", "file");

    /**
     * True for a word that may stand between a label and its value: a filler word (also as OCR misreads it, "N0."), or
     * a word in brackets ("Credit score (Experian): 742").
     */
    static boolean filler(PageWord w) {
        String k = key(w);
        String t = w.text().strip();
        return FILLER.contains(k) || FILLER.contains(lettersFor(k, 'i')) || t.startsWith("(") || t.endsWith(")")
                || t.endsWith("):");
    }

    /** An ID card's field code before its label ("3 DOB", "4d DLN", "4a ISS"). */
    static boolean fieldCode(String norm) {
        return norm.matches("\\d{1,2}[a-z]?");
    }

    /** Task 0178: label words that are only OCR's misreading of a real label ("pl", "d1" for "DL"). */
    static final Set<List<String>> MISREAD_ONLY = Set.of(List.of("pl"), List.of("d1"));

    /**
     * Task 0177: the word read as an ID card's field code glued to a label ("5DD", "4aISS", "3D0B"): the possible label
     * words after the code (each way the code may end: "4aiss" is "4a" + "iss" or "4" + "aiss"), as {@link #matches}
     * compares them. Empty when the word does not start with a field code followed by letters.
     */
    static List<String> afterFieldCode(String k) {
        List<String> rests = new ArrayList<>(2);
        for (int p = 1; p <= 3 && p < k.length() - 1; p++) {
            String rest = k.substring(p);
            if (fieldCode(k.substring(0, p)) && Character.isLetter(rest.charAt(0))) rests.add(rest);
        }
        // Task 0188 (v6d-19): OCR reads a card's field code 5 as "S" ("SDD" for "5DD"). Only before a card's own field
        // labels, so an everyday word that starts with "s" is never taken for a label.
        if (k.length() > 2 && k.charAt(0) == 's' && S_FOR_FIVE.contains(k.substring(1))) rests.add(k.substring(1));
        return rests;
    }

    /** Task 0188: the card field labels a code read as "S" may stand before. */
    private static final Set<String> S_FOR_FIVE = Set.of("dd", "dob", "d0b", "dln", "iss", "exp");

    /** Task 0177: {@code w} is a field code glued to {@code labelWord} ("5DD" for "dd", "3D0B" for "dob"). */
    static boolean matchesAfterFieldCode(String labelWord, PageWord w) {
        for (String rest : afterFieldCode(key(w))) {
            if (labelWord.equals(rest) || labelWord.equals(lettersFor(rest, 'i')) || labelWord.equals(lettersFor(rest, 'l'))) {
                return true;
            }
        }
        return false;
    }

    /** A phrase's first word: the word itself, or (task 0177) a field code glued to it. */
    static boolean matchesFirst(String labelWord, PageWord w) {
        return matches(labelWord, w) || matchesAfterFieldCode(labelWord, w);
    }

    /** Task 0177: the label word starts with a glued field code ("5DD"), so the label stands at its field code. */
    static boolean gluedFieldCode(PageWord w, String labelWord) {
        return !matches(labelWord, w) && matchesAfterFieldCode(labelWord, w);
    }

    static final Map<EntityType, List<List<String>>> OWN = own();

    static final List<List<String>> OTHER = other();

    /** Every phrase, longest first, so the longest label wins ("account holder" before "account"). */
    static final List<Phrase> ALL = all();

    private KindLabels() {
    }

    private static Map<EntityType, List<List<String>>> own() {
        Map<EntityType, List<List<String>>> m = new EnumMap<>(EntityType.class);
        List<List<String>> itin = List.of(p("itin"), p("numero", "itin"), p("número", "itin"), p("individual", "taxpayer", "identification", "number"),
                p("individual", "taxpayer", "identification"), p("individual", "taxpayer", "id"),
                p("indiv", "taxpayer", "id"));
        List<List<String>> ssn = new ArrayList<>(List.of(p("ssn"), p("s.s.n"), p("ss"), p("ssn's"),
                p("social", "security"), p("social", "security", "number"), p("social", "security", "no"),
                p("soc", "sec"), p("soc.sec"), p("socsec"), p("seguro", "social"), p("numero", "de", "seguro", "social"),
                p("número", "de", "seguro", "social")));
        ssn.add(p("ssn/itin"));
        ssn.add(p("ssn", "or", "itin"));
        ssn.add(p("itin", "or", "ssn"));
        ssn.add(p("social", "security", "number", "or", "itin"));
        ssn.add(p("itin/ssn"));
        // Task 0168 (D4, a wider list): "S.S.#", "Social Sec. No.", "SSN/TIN", the military "SSAN".
        ssn.addAll(List.of(p("s.s"), p("social", "sec"), p("social", "security", "account", "number"),
                p("social", "security", "account"), p("ssn/tin"), p("tin/ssn"), p("ssan")));
        m.put(EntityType.SSN, List.copyOf(ssn));
        // Task 0188 (owner 3 Dec 15:25, replaces 0138): an ITIN is never an SSN; its label is not an SSN label. A 9xx
        // value is an ITIN whatever its label, so an SSN label over it is its own label too (the ITIN shape takes only
        // 9xx values, so an SSN under an SSN label is never an ITIN).
        List<List<String>> itinOwn = new ArrayList<>(itin);
        itinOwn.addAll(ssn);
        m.put(EntityType.ITIN, List.copyOf(itinOwn));
        // "pop", "d0b", "do8": how OCR reads a small bold "DOB" on a card.
        m.put(EntityType.DATE_OF_BIRTH, List.of(p("dob"), p("d.o.b"), p("pop"), p("d0b"), p("do8"),
                p("date", "of", "birth"), p("dateof", "birth"), p("date", "ofbirth"), p("birth", "date"),
                p("birthdate"), p("born"), p("birthday"), p("b-date"), p("b'date"), p("bdate"), p("fecha", "de", "nacimiento"), p("f.nac"),
                p("nacido"), p("nacida"),
                // Task 0168: "D/O/B", "D-O-B", "Birth Dt", "Dt. of Birth".
                p("d/o/b"), p("d-o-b"), p("birth", "dt"), p("dt", "of", "birth")));
        m.put(EntityType.CREDIT_CARD_NUMBER, List.of(p("card", "number"), p("card", "no"), p("card"),
                p("credit", "card"), p("debit", "card"), p("credit", "card", "number"), p("debit", "card", "number"),
                p("payment", "card"), p("cc"), p("pan"), p("visa"), p("mastercard"), p("master", "card"), p("amex"),
                p("american", "express"), p("discover"), p("tarjeta"), p("numero", "de", "tarjeta"),
                p("número", "de", "tarjeta"),
                // Task 0168: "Visa/MC", "MC".
                p("visa/mc"), p("visa/mastercard"), p("mc")));
        m.put(EntityType.CREDIT_SCORE, List.of(p("credit", "score"), p("fico"), p("fico", "score"),
                p("vantagescore"), p("vantage", "score"), p("beacon"), p("beacon", "score"), p("empirica"),
                p("credit", "rating"), p("your", "credit", "score"), p("puntaje", "de", "credito"),
                p("puntaje", "de", "crédito"), p("puntuacion", "de", "credito"), p("puntuación", "de", "crédito")));
        m.put(EntityType.BANK_ROUTING_NUMBER, List.of(p("routing"), p("routing", "number"), p("aba"),
                p("aba", "routing"), p("rtn"), p("r/t"), p("transit", "number"), p("routing/transit"),
                p("routing", "transit"), p("bank", "routing"), p("bnk", "rte"), p("ruta"), p("numero", "de", "ruta"),
                // Task 0168: "ABA/Routing", "Transit/Routing", "Routing & Transit", "Transit No.".
                p("aba/routing"), p("routing/aba"), p("transit/routing"), p("transit")));
        m.put(EntityType.BANK_ACCOUNT_NUMBER, List.of(p("account"), p("account", "number"), p("acct"), p("acc"),
                p("a/c"), p("checking"), p("savings"), p("checking", "account"), p("savings", "account"),
                p("bank", "account"), p("deposit", "account"), p("cuenta"), p("numero", "de", "cuenta"),
                p("número", "de", "cuenta"),
                // Task 0168: "DDA" (demand deposit account), v6's "Account to Draft".
                p("dda"), p("demand", "deposit", "account"), p("account", "to", "draft")));
        m.put(EntityType.EIN, List.of(p("ein"), p("fein"), p("e.i.n"),
                p("employer", "identification", "number"), p("employer", "id"), p("employer", "identification"),
                p("federal", "tax", "id"), p("federal", "employer", "id"), p("tax", "id"), p("tin"),
                p("business", "tax", "id"), p("fed", "employer"), p("federal", "employer"),
                p("numero", "de", "identificacion", "patronal"), p("número", "de", "identificación", "patronal"),
                // Task 0168: "F.E.I.N.", "Fed ID".
                p("f.e.i.n"), p("fed", "id"), p("fed", "tax", "id")));
        // "pl", "d1": how OCR reads a small bold "DL" on a card.
        m.put(EntityType.DRIVERS_LICENSE_NUMBER, List.of(p("dl"), p("d.l"), p("dln"), p("pl"), p("d1"),
                p("driver's", "license"), p("drivers", "license"), p("driver", "license"), p("driver's", "licence"),
                p("drivers", "licence"), p("driver", "licence"), p("drv", "lic"), p("dr", "lic"),
                p("driver", "lic"), p("driver's", "lic"), p("drivers", "lic"), // "Driver Lic. No." (0167 benchmark, v6 bank application)
                p("operator's", "license"),
                // Task 0168: "Operators License", "Operator License", "CDL" (commercial). "License #" or "Lic. No." alone
                // stays no licence label (task 0047; v6's real-estate "License #" must not be covered).
                p("operators", "license"), p("operator", "license"), p("operator's", "licence"),
                p("operators", "licence"), p("operator", "licence"), p("cdl"),
                p("chauffeur's", "license"), p("licencia", "de", "conducir"), p("dmv", "number"),
                p("dlno"), p("dl-no"), p("license-number"), p("licence-number"),
                // Task 0237 (v6e-20): "4d LIC NO" on a licence card. "4d" is the card's field code for the licence
                // number, so "LIC" counts right after it (also glued, "4dLIC"); "Lic. No." alone stays no licence
                // label (task 0047).
                p("4d", "lic"), p("4dlic"),
                // Task 0244 (v6e-12's bank application, "(DL No.)"): how the reading service read "DL" there, as "pl"
                // and "d1" above.
                p("dli")));
        m.put(EntityType.PASSPORT_NUMBER, List.of(p("passport"), p("passport", "number"), p("pasaporte"),
                p("passport", "no"), p("pp"),
                // Task 0168: "PPT No.", "Passport Card No." (whole, so "Card No." is not read as a card label).
                p("ppt"), p("passport", "card"), p("passport", "card", "no"), p("passport", "card", "number")));
        // Task 0291 (owner 8 Dec 21:03): a foreign national ID card's number. Only whole national-ID captions: "ID number"
        // or "ID card" alone label too many other numbers (member, employee and customer IDs), and "State ID" stays no
        // label (a US state ID is a licence-kind document; on a W-2 it is the employer's state number).
        m.put(EntityType.NATIONAL_ID_NUMBER, List.of(p("national", "id"), p("national", "id", "number"),
                p("national", "id", "no"), p("national", "identity", "number"), p("national", "identity", "card"),
                p("national", "identification", "number"), p("national", "id", "card"), p("identity", "card"),
                p("identity", "card", "number"), p("identity", "card", "no"), p("id", "card", "number"),
                p("id", "card", "no"), p("dni"), p("nie"), p("curp"), p("bsn"), p("personalausweis"),
                p("personalausweisnummer"), p("documento", "nacional", "de", "identidad"), p("cedula"), p("cédula"),
                p("cedula", "de", "identidad"), p("cédula", "de", "identidad"),
                // Task 0302 (ts1w's ID cards): the card number's own caption on a German, a Dutch and a Mexican card
                // ("Ausweisnummer", "Documentnummer", "CIC", the voter card's identification code).
                p("ausweisnummer"), p("ausweis", "nr"), p("documentnummer"), p("cic")));
        // "cwv": how OCR reads "CVV" in an image (the hard set's IMAGE case).
        m.put(EntityType.CVV, List.of(p("cvv"), p("cwv"), p("cvv2"), p("cvc"), p("cvc2"), p("cv2"), p("csc"), p("cvn"),
                p("card", "security", "code"), p("card", "verification", "code"), p("card", "code"),
                p("security", "code"), p("sec", "code"), p("codigo", "de", "seguridad"), p("código", "de", "seguridad"),
                // Task 0168: "CVV/CVC". "CID" alone stays out: alone it is often a customer id (task 0062 asks card words).
                p("cvv/cvc"), p("cvc/cvv"),
                // Task 0237 (v6e-09): "Card Verification Value", what CVV stands for.
                p("card", "verification", "value")));
        m.put(EntityType.PIN, List.of(p("pin"), p("p.i.n"), p("nip"), p("pin", "code"),
                p("personal", "identification", "number")));
        return m;
    }

    /**
     * Labels of something else: business references, transaction and trace numbers, an ID card's document
     * discriminator and issue/expiry fields, vehicle, parcel and loan numbers, phones, addresses, other dates.
     */
    private static List<List<String>> other() {
        return List.of(p("ref"), p("reference"), p("reference", "number"), p("ref", "no"), p("trans"),
                p("transaction"), p("transaction", "id"), p("trans", "id"), p("confirmation"), p("conf"),
                p("trace"), p("trace", "number"), p("dd"), p("iss"), p("issued"), p("issue"), p("issue", "date"),
                p("date", "issued"), p("exp"), p("expires"), p("expiry"), p("expiration"), p("expiration", "date"),
                p("exp", "date"), p("valid"), p("valid", "thru"), p("valid", "through"), p("rev"), p("parcel"), p("vin"),
                p("loan"), p("loan", "number"), p("member"), p("member", "number"), p("member", "id"), p("member", "no"),
                // Task 0190 (v6d-09): a timeshare's owner number is a member number; "Owner" alone labels a name.
                p("owner", "no"), p("owner", "number"), p("owner", "id"), p("policy"),
                p("claim"), p("case"), p("invoice"), p("order"), p("contract"), p("customer"), p("customer", "id"),
                p("tracking"), p("serial"), p("batch"), p("lot"), p("part"), p("receipt"), p("ticket"),
                p("employee"), p("employee", "id"), p("student"), p("patient"), p("file", "number"), p("file", "no"), p("application"),
                p("document"), p("form"), p("check"), p("cheque"), p("phone"), p("telephone"), p("tel"), p("fax"),
                p("mobile"), p("cell"), p("zip"), p("zip", "code"), p("postal", "code"), p("address"), p("addr"), p("street"), // "addr": an ID card's field (0195)
                p("apt"), p("suite"), p("unit"), p("page"), p("account", "owner"), p("account", "holder"),
                p("account", "name"), p("account", "type"), p("account", "information"), p("account", "info"),
                p("name", "on", "account"), p("business", "license"), p("business", "license", "number"),
                p("professional", "license", "number"), p("contractor", "license", "number"), p("business", "licence", "number"), p("license", "plate"), p("signed"),
                p("date", "signed"), p("signature", "date"), p("effective"), p("effective", "date"), p("statement"),
                p("statement", "date"), p("payment"), p("payment", "date"), p("due"), p("due", "date"), p("closing"),
                p("closing", "date"), p("date"), p("dated"), p("amount"), p("total"), p("balance"), p("class"),
                p("restrictions"), p("endorsements"), p("height"), p("weight"), p("sex"), p("eyes"), p("hgt"),
                p("wgt"), p("state", "id"), p("employer", "state", "id"));
    }

    private static List<Phrase> all() {
        java.util.Map<List<String>, Set<EntityType>> byWords = new java.util.LinkedHashMap<>();
        OWN.forEach((kind, phrases) -> phrases.forEach(words ->
                byWords.computeIfAbsent(words, w -> java.util.EnumSet.noneOf(EntityType.class)).add(kind)));
        OTHER.forEach(words -> byWords.putIfAbsent(words, java.util.EnumSet.noneOf(EntityType.class)));
        List<Phrase> all = new ArrayList<>();
        byWords.forEach((words, kinds) -> all.add(new Phrase(words, Set.copyOf(kinds))));
        all.sort((a, b) -> Integer.compare(b.words().size(), a.words().size()));
        return List.copyOf(all);
    }

    private static List<String> p(String... words) {
        return List.of(words);
    }

    /** True when {@code w} reads as the label word, also as OCR misreads it with digits ("Acc0unt", "Rout1ng"). */
    static boolean matches(String labelWord, PageWord w) {
        String k = key(w);
        if (labelWord.equals(k)) return true;
        // Task 0236 (v6e-10, "(SS.N.)"): an abbreviation's full stops, wherever they stand, do not change it.
        if (k.indexOf('.') >= 0 && k.length() > 1 && labelWord.replace(".", "").equals(k.replace(".", ""))) return true;
        return k.chars().anyMatch(Character::isLetter) && (labelWord.equals(lettersFor(k, 'i'))
                || labelWord.equals(lettersFor(k, 'l')));
    }

    /** OCR's digits for letters in a word: 0 for o, 1 for i or l, 5 for s, 8 for b. */
    static String lettersFor(String k, char one) {
        return k.replace('0', 'o').replace('1', one).replace('5', 's').replace('8', 'b');
    }

    /** A word as labels compare it: lower case, typographic apostrophe straightened, a trailing "#" dropped. */
    static String key(PageWord w) {
        String n = w.norm().replace('’', '\'');
        while (n.endsWith("#")) n = n.substring(0, n.length() - 1);
        if (n.endsWith(".")) n = n.substring(0, n.length() - 1);
        return n;
    }
}
