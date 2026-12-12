// 0329b (plan docs/work/0329b-suspect-list-poc.md, design chat OK 11 Dec 21:55): steps 1 and 3 on CPU, with the
// product's own rules (libraries of next 227f46b2). Script only, no product change; nothing tuned after the run.
//
//   suspects: every candidate our readers saw on each page (docTR and the final check's Tesseract reading, cached by
//             ground.mjs): runs of 1-4 words on one line with >= 4 digits or a date shape; every field of a confirmed
//             machine-readable zone (MrzZone, OCR-tolerant); with --dump, every placed finding of the round. Merged by
//             place. Writes <out>/<set>/<file>.p<page>.suspects.json.
//   prove:    reads the clerk's answers (ClerkAsk.java, variant S1) and decides each suspect by the plan's rules:
//             cover only with our proof (kind's check with no other label claiming it, or its own label found by
//             OwnLabelRule; zone fields by their check digits); keep only with a not_sensitive answer whose reason is
//             on the page, no sensitive own label beside it and no passing check with its label; else a person.
//             Writes <out>/<set>/<file>.p<page>.S1.decisions.json.
// Prints counts only, never a value. Made-up documents only.
//
// java -cp '<libs>/*' Proof.java suspects --set ts1w --set-dir <dir> --readings <dir> --out <dir> [--dump <sql>]
// java -cp '<libs>/*' Proof.java prove    --set ts1w --set-dir <dir> --readings <dir> --out <dir> --answers <dir>
import com.securedoc.platform.application.detection.ownlabel.DateRole;
import com.securedoc.platform.application.detection.ownlabel.MrzZone;
import com.securedoc.platform.application.detection.ownlabel.OwnLabelRule;
import com.securedoc.platform.application.detection.ownlabel.PageWord;
import com.securedoc.platform.application.detection.ownlabel.PageWords;
import com.securedoc.platform.application.detection.ownlabel.ValuePlace;
import com.securedoc.platform.application.detection.ownlabel.ValueShape;
import com.securedoc.platform.application.port.out.TextExtractionPort.ExtractionSource;
import com.securedoc.platform.application.port.out.TextExtractionPort.PageText;
import com.securedoc.platform.application.port.out.TextExtractionPort.TextSpan;
import com.securedoc.platform.domain.finding.EntityType;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

public class Proof {

    static final ObjectMapper JSON = new ObjectMapper();
    static final LocalDate TODAY = LocalDate.of(2026, 12, 11);
    static final Pattern DATE = Pattern.compile(
            "^(\\d{1,2})[/.\\- ](\\d{1,2})[/.\\- ](\\d{2}|\\d{4})$|^(\\d{4})[/.\\-](\\d{1,2})[/.\\-](\\d{1,2})$"
                    + "|^[A-Za-z]{3,9}\\.? \\d{1,2},? \\d{4}$|^\\d{1,2} [A-Za-z]{3,9}\\.? \\d{4}$");
    /** The kinds the entity covers (round 13's ts1w entity). */
    static final List<EntityType> KINDS = List.of(EntityType.SSN, EntityType.DATE_OF_BIRTH, EntityType.CREDIT_CARD_NUMBER,
            EntityType.CREDIT_SCORE, EntityType.CVV, EntityType.PIN, EntityType.BANK_ROUTING_NUMBER,
            EntityType.BANK_ACCOUNT_NUMBER, EntityType.DRIVERS_LICENSE_NUMBER, EntityType.PASSPORT_NUMBER,
            EntityType.NATIONAL_ID_NUMBER);
    /** Kinds with a check of their own characters (SSN rules, Luhn, ABA). */
    static final List<EntityType> CHECKED = List.of(EntityType.SSN, EntityType.CREDIT_CARD_NUMBER,
            EntityType.BANK_ROUTING_NUMBER);

    record Word(String text, double l, double t, double w, double h) {
    }

    /** One reading of a page as the product's PageWords: words grouped into rows by their centres, left to right. */
    record Reading(PageWords page, List<PageWord> words) {
    }

    static Reading reading(List<Word> words) {
        List<Word> sorted = new ArrayList<>(words);
        sorted.sort(Comparator.comparingDouble(Word::t));
        List<List<Word>> rows = new ArrayList<>();
        for (Word w : sorted) {
            List<Word> row = null;
            for (List<Word> r : rows) {
                Word a = r.get(0);
                double ca = a.t + a.h / 2, cw = w.t + w.h / 2;
                if (Math.abs(ca - cw) < Math.min(a.h, w.h) / 2) { row = r; break; }
            }
            if (row == null) rows.add(row = new ArrayList<>());
            row.add(w);
        }
        StringBuilder text = new StringBuilder();
        List<TextSpan> spans = new ArrayList<>();
        for (List<Word> r : rows) {
            r.sort(Comparator.comparingDouble(Word::l));
            for (int i = 0; i < r.size(); i++) {
                Word w = r.get(i);
                if (i > 0) text.append(' ');
                int s = text.length();
                text.append(w.text.replaceAll("\\s+", ""));
                if (text.length() > s) spans.add(new TextSpan(s, text.length(), w.l, w.t, w.w, w.h, 1.0));
            }
            text.append('\n');
        }
        PageWords page = PageWords.fromPageText(new PageText(1, 1000, 1000, text.toString(), spans,
                ExtractionSource.OCR, 1.0));
        return new Reading(page, page.words());
    }

    static List<Word> words(Path file) throws Exception {
        List<Word> out = new ArrayList<>();
        if (!Files.exists(file)) return out;
        for (JsonNode w : JSON.readTree(file.toFile())) {
            JsonNode b = w.get("box");
            String t = w.get("text").asString("");
            if (t.isBlank()) continue;
            out.add(new Word(t, b.get(0).asDouble(), b.get(1).asDouble(), b.get(2).asDouble(), b.get(3).asDouble()));
        }
        return out;
    }

    static double[] union(List<PageWord> ws) {
        double l = 1, t = 1, r = 0, b = 0;
        for (PageWord w : ws) {
            l = Math.min(l, w.left()); t = Math.min(t, w.top());
            r = Math.max(r, w.left() + w.width()); b = Math.max(b, w.top() + w.height());
        }
        return new double[] {l, t, r - l, b - t};
    }

    static double share(double[] a, double[] b) {
        double ix = Math.max(0, Math.min(a[0] + a[2], b[0] + b[2]) - Math.max(a[0], b[0]));
        double iy = Math.max(0, Math.min(a[1] + a[3], b[1] + b[3]) - Math.max(a[1], b[1]));
        return a[2] * a[3] > 0 ? ix * iy / (a[2] * a[3]) : 0;
    }

    static int digits(String s) {
        return (int) s.chars().filter(Character::isDigit).count();
    }

    /** A suspect: our candidate at one place, with what each reader read there. */
    static final class Suspect {
        int id;
        double[] box;
        Map<String, String> read = new LinkedHashMap<>();
        String source; // runs | zone | finding
        String zoneKind; // the zone field's kind, when it is one
    }

    static void add(List<Suspect> list, double[] box, String reader, String text, String source, String zoneKind) {
        for (Suspect s : list) {
            if (share(s.box, box) >= 0.3 || share(box, s.box) >= 0.3) {
                s.read.putIfAbsent(reader, text);
                if (zoneKind != null && s.zoneKind == null) { s.zoneKind = zoneKind; s.source = "zone"; }
                return;
            }
        }
        Suspect s = new Suspect();
        s.id = list.size() + 1;
        s.box = box;
        s.read.put(reader, text);
        s.source = source;
        s.zoneKind = zoneKind;
        list.add(s);
    }

    /** Runs of 1-4 words on one row with at least 4 digits, or a date shape; and every confirmed zone's fields. */
    static void suspectsOf(List<Suspect> list, String reader, Reading r) {
        List<PageWord> ws = r.words();
        for (int i = 0; i < ws.size(); i++) {
            for (int n = 1; n <= 4 && i + n <= ws.size(); n++) {
                List<PageWord> run = ws.subList(i, i + n);
                if (n > 1 && Math.abs(run.get(n - 1).top() - run.get(0).top()) > run.get(0).height() / 2) break;
                String text = String.join(" ", run.stream().map(PageWord::text).toList());
                String bare = text.replaceAll("[,;:]+$", "");
                if (!Character.isLetterOrDigit(bare.isEmpty() ? ' ' : bare.charAt(0)) && n > 1) continue;
                boolean number = digits(bare) >= 4 && (n == 1 || digits(run.get(0).text()) > 0)
                        && (n == 1 || digits(run.get(n - 1).text()) > 0);
                if (number || DATE.matcher(bare).matches()) {
                    // The longest run wins at a place: a shorter run inside it merges into it.
                    add(list, union(run), reader, bare, "runs", null);
                }
            }
        }
        String text = r.page().text();
        for (MrzZone.Zone z : MrzZone.find(text, true)) {
            List<MrzZone.Field> fields = new ArrayList<>();
            if (z.number() != null) fields.add(z.number());
            if (z.birth() != null) fields.add(z.birth());
            fields.addAll(z.personal());
            for (MrzZone.Field f : fields) {
                List<PageWord> at = r.page().wordsAt(ValuePlace.ofText(f.start(), f.end()));
                if (at.isEmpty()) continue;
                double[] b = union(at);
                // A field inside a long zone word: its share of the word's width, by character position.
                PageWord w = at.get(0);
                if (at.size() == 1 && w.end() > w.start()) {
                    double per = w.width() / (w.end() - w.start());
                    b = new double[] {w.left() + per * (f.start() - w.start()), w.top(), per * (f.end() - f.start()), w.height()};
                }
                add(list, b, reader, f.value(), "zone", f.kind().name());
            }
        }
    }

    // ------------------------------------------------------------------------------------------------ prove
    static EntityType kindOf(String kind) {
        String k = kind == null ? "" : kind.toLowerCase(Locale.ROOT).replaceAll("[^a-z]", "");
        if (k.contains("notsensitive")) return null;
        if (k.matches(".*(itin|ssn|socialsecurity|taxpayer|taxid).*")) return EntityType.SSN;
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
        return null;
    }

    /** Our proof that the value at this place is of this kind, in one reading; null when there is none. */
    static String proof(EntityType kind, Suspect s, Map<String, Reading> readings) {
        if (s.zoneKind != null) {
            EntityType z = EntityType.valueOf(s.zoneKind);
            boolean same = z == kind || (z == EntityType.NATIONAL_ID_NUMBER || z == EntityType.PASSPORT_NUMBER)
                    && (kind == EntityType.NATIONAL_ID_NUMBER || kind == EntityType.PASSPORT_NUMBER);
            return same ? "ZONE_CHECK_DIGITS" : null;
        }
        ValuePlace place = ValuePlace.ofBox(s.box[0], s.box[1], s.box[2], s.box[3]);
        for (var e : readings.entrySet()) {
            PageWords page = e.getValue().page();
            if (page.wordsAt(place).isEmpty()) continue;
            String text = String.join(" ", page.wordsAt(place).stream().map(PageWord::text).toList());
            if (kind == EntityType.DATE_OF_BIRTH && DateRole.hasRole(page, place)) continue;
            if (OwnLabelRule.evaluate(kind, page, place, TODAY).covers()) return "OWN_LABEL@" + e.getKey();
            if (CHECKED.contains(kind) && OwnLabelRule.shapeOf(kind, text, TODAY) == ValueShape.STRONG
                    && OwnLabelRule.otherLabel(kind, page, place, TODAY) == null) {
                return "CHECK_NO_OTHER_LABEL@" + e.getKey();
            }
        }
        return null;
    }

    /** Any sensitive kind's own label beside the value, or a passing check with its label (keep is then refused). */
    static String sensitiveEvidence(Suspect s, Map<String, Reading> readings) {
        for (EntityType kind : KINDS) {
            String p = proof(kind, s, readings);
            if (p != null) return kind + ":" + p;
        }
        return null;
    }

    /** 0329's grounding: the claim's characters as a run of 1-8 words in one reading, centred in its widened box. */
    static double[] grounded(JsonNode claim, Map<String, Reading> readings) {
        String v = comparable(claim.path("value").asString(""));
        JsonNode b = claim.path("box");
        if (v.length() < 4 || b.size() != 4) return null;
        double x0 = b.get(0).asDouble() / 1000, y0 = b.get(1).asDouble() / 1000;
        double x1 = b.get(2).asDouble() / 1000, y1 = b.get(3).asDouble() / 1000;
        double pad = (y1 - y0) / 2;
        for (Reading r : readings.values()) {
            List<PageWord> ws = r.words();
            for (int i = 0; i < ws.size(); i++) {
                StringBuilder joined = new StringBuilder();
                for (int j = i; j < Math.min(ws.size(), i + 8); j++) {
                    joined.append(comparable(ws.get(j).text()));
                    if (joined.toString().equals(v)) {
                        double[] at = union(ws.subList(i, j + 1));
                        double cx = at[0] + at[2] / 2, cy = at[1] + at[3] / 2;
                        if (cx >= x0 - pad && cx <= x1 + pad && cy >= y0 - pad && cy <= y1 + pad) return at;
                        break;
                    }
                    if (!v.startsWith(joined.toString())) break;
                }
            }
        }
        return null;
    }

    static String comparable(String s) {
        return s == null ? "" : s.toLowerCase(Locale.ROOT).replaceAll("[^\\p{L}\\p{N}]", "");
    }

    // ------------------------------------------------------------------------------------------------ main
    public static void main(String[] args) throws Exception {
        String mode = args[0];
        Map<String, String> opt = new LinkedHashMap<>();
        for (int i = 1; i + 1 < args.length; i += 2) opt.put(args[i], args[i + 1]);
        String set = opt.get("--set");
        Path setDir = Path.of(opt.get("--set-dir"));
        Path readingsDir = Path.of(opt.get("--readings"));
        Path out = Path.of(opt.get("--out")).resolve(set);
        Files.createDirectories(out);
        JsonNode index = JSON.readTree(setDir.resolve("_index.json").toFile());
        Map<String, List<double[]>> findingBoxes = opt.containsKey("--dump") ? Dump.placed(Path.of(opt.get("--dump")))
                : Map.of();
        Map<String, Integer> counts = new LinkedHashMap<>();
        for (JsonNode doc : index.get("documents")) {
            String file = doc.get("file").asString();
            for (int page = 1; page <= doc.get("pages").asInt(); page++) {
                String key = file + ".p" + page;
                Map<String, Reading> readings = new LinkedHashMap<>();
                readings.put("doctr", reading(words(readingsDir.resolve(key + ".doctr.json"))));
                readings.put("tesseract", reading(words(readingsDir.resolve(key + ".tess.json"))));
                Path suspectsFile = out.resolve(key + ".suspects.json");
                if (mode.equals("suspects")) {
                    List<Suspect> list = new ArrayList<>();
                    for (var e : readings.entrySet()) suspectsOf(list, e.getKey(), e.getValue());
                    for (double[] b : findingBoxes.getOrDefault(file + "#" + page, List.of())) {
                        String under = String.join(" ", readings.get("doctr").page()
                                .wordsAt(ValuePlace.ofBox(b[0], b[1], b[2], b[3])).stream().map(PageWord::text).toList());
                        add(list, b, "finding", under, "finding", null);
                    }
                    List<Map<String, Object>> rows = new ArrayList<>();
                    for (Suspect s : list) {
                        Map<String, Object> m = new LinkedHashMap<>();
                        m.put("id", s.id);
                        m.put("box", s.box);
                        m.put("read", s.read);
                        m.put("source", s.source);
                        if (s.zoneKind != null) m.put("zoneKind", s.zoneKind);
                        rows.add(m);
                        counts.merge("suspects:" + s.source, 1, Integer::sum);
                    }
                    Files.writeString(suspectsFile, JSON.writeValueAsString(rows));
                    counts.merge("pages", 1, Integer::sum);
                } else {
                    prove(opt, set, doc, page, key, readings, suspectsFile, out, counts);
                }
            }
        }
        System.out.println(set + " " + mode + " " + JSON.writeValueAsString(counts));
    }

    static void prove(Map<String, String> opt, String set, JsonNode doc, int page, String key,
                      Map<String, Reading> readings, Path suspectsFile, Path out, Map<String, Integer> counts)
            throws Exception {
        if (!Files.exists(suspectsFile)) return;
        List<Suspect> list = new ArrayList<>();
        for (JsonNode n : JSON.readTree(suspectsFile.toFile())) {
            Suspect s = new Suspect();
            s.id = n.get("id").asInt();
            JsonNode b = n.get("box");
            s.box = new double[] {b.get(0).asDouble(), b.get(1).asDouble(), b.get(2).asDouble(), b.get(3).asDouble()};
            n.get("read").properties().forEach(e -> s.read.put(e.getKey(), e.getValue().asString()));
            s.source = n.get("source").asString();
            s.zoneKind = n.has("zoneKind") ? n.get("zoneKind").asString() : null;
            list.add(s);
        }
        Path folder = Path.of(opt.get("--answers")).resolve(set);
        Path answerFile = null;
        try (var walk = Files.walk(folder)) {
            answerFile = walk.filter(p -> p.getFileName().toString().equals(key + ".S1.json")).findFirst().orElse(null);
        }
        JsonNode answer = null;
        if (answerFile != null) {
            String content = JSON.readTree(answerFile.toFile()).path("content").asString("");
            int a = content.indexOf('{'), z = content.lastIndexOf('}');
            if (a >= 0 && z > a) {
                try { answer = JSON.readTree(content.substring(a, z + 1)); } catch (Exception unparsed) { answer = null; }
            }
        }
        String pageText = readings.values().stream().map(r -> r.page().text()).reduce("", String::concat);
        String pageComparable = comparable(pageText);
        Map<Integer, JsonNode> byId = new LinkedHashMap<>();
        if (answer != null) for (JsonNode a : answer.path("answers")) byId.putIfAbsent(a.path("id").asInt(-1), a);
        List<Map<String, Object>> decisions = new ArrayList<>();
        for (Suspect s : list) {
            Map<String, Object> d = new LinkedHashMap<>();
            d.put("id", s.id);
            d.put("box", s.box);
            d.put("source", s.source);
            JsonNode a = byId.get(s.id);
            String outcome;
            String why;
            if (answer == null) { outcome = "PERSON"; why = "NO_ANSWER"; }
            else if (a == null) { outcome = "PERSON"; why = "NOT_ANSWERED"; }
            else {
                String kindWord = a.path("kind").asString("");
                d.put("clerkKind", kindWord);
                d.put("clerkReason", a.path("reason").asString(""));
                EntityType kind = kindOf(kindWord);
                boolean notSensitive = kindWord.toLowerCase(Locale.ROOT).contains("not_sensitive")
                        || kindWord.toLowerCase(Locale.ROOT).contains("not sensitive");
                if (kindWord.toLowerCase(Locale.ROOT).contains("unreadable")) { outcome = "PERSON"; why = "UNREADABLE"; }
                else if (kind != null) {
                    String p = proof(kind, s, readings);
                    d.put("kind", kind.name());
                    if (p != null) { outcome = "COVER"; why = p; }
                    else { outcome = "PERSON"; why = "NO_PROOF:" + kind; }
                } else if (notSensitive) {
                    String reason = comparable(a.path("reason").asString(""));
                    String evidence = sensitiveEvidence(s, readings);
                    boolean reasonOnPage = reason.length() >= 4
                            && pageComparable.contains(reason.substring(0, Math.min(40, reason.length())));
                    if (evidence != null) { outcome = "PERSON"; why = "KEEP_REFUSED:" + evidence; }
                    else if (!reasonOnPage) { outcome = "PERSON"; why = "KEEP_REASON_NOT_ON_PAGE"; }
                    else { outcome = "KEEP"; why = "NOT_SENSITIVE"; }
                } else { outcome = "PERSON"; why = "KIND_NOT_COVERED:" + kindWord; }
            }
            d.put("outcome", outcome);
            d.put("why", why);
            decisions.add(d);
            counts.merge(outcome, 1, Integer::sum);
        }
        // Values the clerk adds outside the list: grounded as in 0329 (the same characters as a run of words in one
        // reading, centred in its box widened by half its height), then covered only with the same proof. Never keep
        // or clear anything.
        List<Map<String, Object>> more = new ArrayList<>();
        if (answer != null) for (JsonNode m : answer.path("more")) {
            Map<String, Object> d = new LinkedHashMap<>();
            EntityType kind = kindOf(m.path("kind").asString(""));
            double[] at = grounded(m, readings);
            d.put("kind", kind == null ? m.path("kind").asString("") : kind.name());
            d.put("box", at);
            String outcome = "NONE";
            String why = kind == null ? "KIND_NOT_COVERED" : at == null ? "NOT_GROUNDED" : null;
            if (why == null) {
                Suspect t = new Suspect();
                t.box = at;
                String p = proof(kind, t, readings);
                outcome = p != null ? "COVER" : "NONE";
                why = p != null ? p : "NO_PROOF:" + kind;
            }
            d.put("outcome", outcome);
            d.put("why", why);
            more.add(d);
            counts.merge("more:" + outcome, 1, Integer::sum);
        }
        Map<String, Object> pageOut = new LinkedHashMap<>();
        pageOut.put("file", doc.get("file").asString());
        pageOut.put("folder", doc.get("folder").asString());
        pageOut.put("page", page);
        pageOut.put("answered", answer != null);
        pageOut.put("unreadable", answer == null ? 0 : answer.path("unreadable").size());
        pageOut.put("more", more);
        pageOut.put("decisions", decisions);
        Files.writeString(out.resolve(key + ".S1.decisions.json"), JSON.writeValueAsString(pageOut));
    }

    /** The round's placed findings (any status), by file and page: their boxes, from the dump. */
    static final class Dump {
        static Map<String, List<double[]>> placed(Path sql) throws Exception {
            List<String> lines = Files.readAllLines(sql);
            Map<String, String> fileOf = new LinkedHashMap<>();
            Map<String, List<double[]>> out = new LinkedHashMap<>();
            List<String> docCols = null, findCols = null;
            String table = null;
            for (String l : lines) {
                if (l.startsWith("COPY public.")) {
                    table = l.substring(12, l.indexOf(' ', 12));
                    List<String> cols = List.of(l.substring(l.indexOf('(') + 1, l.indexOf(')')).split(", "));
                    if (table.equals("documents")) docCols = cols;
                    if (table.equals("findings")) findCols = cols;
                    continue;
                }
                if (l.equals("\\.")) { table = null; continue; }
                if (table == null) continue;
                String[] v = l.split("\t", -1);
                if (table.equals("documents")) fileOf.put(v[docCols.indexOf("id")], v[docCols.indexOf("file_name")]);
                if (table.equals("findings")) {
                    String left = v[findCols.indexOf("bbox_left")];
                    if (left.equals("\\N") || v[findCols.indexOf("status")].equals("DISMISSED")) continue;
                    String file = fileOf.get(v[findCols.indexOf("document_id")]);
                    if (file == null) continue;
                    out.computeIfAbsent(file + "#" + v[findCols.indexOf("page_number")], k -> new ArrayList<>())
                            .add(new double[] {Double.parseDouble(left), Double.parseDouble(v[findCols.indexOf("bbox_top")]),
                                    Double.parseDouble(v[findCols.indexOf("bbox_width")]),
                                    Double.parseDouble(v[findCols.indexOf("bbox_height")])});
                }
            }
            return out;
        }
    }
}
