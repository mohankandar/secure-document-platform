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
//   asked:    0329c (plan docs/work/0329c-asked-items-poc.md, OK 12 Dec 04:05). With --dump, the round's placed DETECTED
//             findings (the items the product asks a person about), each matched by place to its suspects; with --all,
//             every suspect is an item. Writes <out>/<set>/<file>.p<page>.asked.json.
//   decide:   0329c's rules on the clerk's C1 answers: cover only a kind switched on (--kinds-on) with our proof; keep
//             only on positive proof of not-sensitive (another label claims it and no own label of its kind, already
//             masked, or a non-birth date role), never on the clerk's word, never a 4-digit group of a longer number;
//             else a person. Never clears a page, never removes a cover. Writes <file>.p<page>.C1.decisions.json.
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

    /** 0329d (--rules d): a cover needs the kind's own label; a passing check alone never proves. */
    static boolean RULES_D = false;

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
            if (!RULES_D && CHECKED.contains(kind) && OwnLabelRule.shapeOf(kind, text, TODAY) == ValueShape.STRONG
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
        Map<String, List<Map<String, Object>>> askedItems = mode.equals("asked") && opt.containsKey("--dump")
                ? Dump.asked(Path.of(opt.get("--dump"))) : Map.of();
        RULES_D = "d".equals(opt.get("--rules"));
        List<EntityType> kindsOn = opt.containsKey("--kinds-on")
                ? java.util.Arrays.stream(opt.get("--kinds-on").split(",")).map(EntityType::valueOf).toList() : KINDS;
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
                } else if (mode.equals("asked")) {
                    if (!Files.exists(suspectsFile)) continue;
                    List<Suspect> list = loadSuspects(suspectsFile);
                    List<Map<String, Object>> items = new ArrayList<>();
                    java.util.TreeSet<Integer> ids = new java.util.TreeSet<>();
                    if (opt.containsKey("--all")) {
                        for (Suspect s : list) {
                            Map<String, Object> it = new LinkedHashMap<>();
                            it.put("box", s.box);
                            it.put("ids", List.of(s.id));
                            items.add(it);
                            ids.add(s.id);
                        }
                    } else {
                        for (Map<String, Object> f : askedItems.getOrDefault(file + "#" + page, List.of())) {
                            double[] b = (double[]) f.get("box");
                            List<Integer> at = list.stream().filter(s -> share(b, s.box) >= 0.5 || share(s.box, b) >= 0.5)
                                    .map(s -> s.id).toList();
                            Map<String, Object> it = new LinkedHashMap<>(f);
                            it.put("ids", at);
                            items.add(it);
                            ids.addAll(at);
                            counts.merge(at.isEmpty() ? "items:no-suspect" : "items:asked", 1, Integer::sum);
                        }
                    }
                    if (items.isEmpty()) continue;
                    Files.writeString(out.resolve(key + ".asked.json"), JSON.writeValueAsString(Map.of("ids", ids, "items", items)));
                    counts.merge("pages", 1, Integer::sum);
                } else if (mode.equals("decide")) {
                    decide(opt, set, doc, page, key, readings, suspectsFile, out, counts, kindsOn);
                } else {
                    prove(opt, set, doc, page, key, readings, suspectsFile, out, counts);
                }
            }
        }
        System.out.println(set + " " + mode + " " + JSON.writeValueAsString(counts));
    }

    static List<Suspect> loadSuspects(Path suspectsFile) throws Exception {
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
        return list;
    }

    static JsonNode answerOf(Path folder, String name) throws Exception {
        Path answerFile;
        try (var walk = Files.walk(folder)) {
            answerFile = walk.filter(p -> p.getFileName().toString().equals(name)).findFirst().orElse(null);
        }
        if (answerFile == null) return null;
        String content = JSON.readTree(answerFile.toFile()).path("content").asString("");
        int a = content.indexOf('{'), z = content.lastIndexOf('}');
        if (a < 0 || z <= a) return null;
        try { return JSON.readTree(content.substring(a, z + 1)); } catch (Exception unparsed) { return null; }
    }

    /** 0329c: positive proof that the value at this place is not sensitive; null when there is none. */
    static String notSensitiveProof(EntityType itemKind, Suspect t, List<Suspect> suspects, Map<String, Reading> readings) {
        ValuePlace place = ValuePlace.ofBox(t.box[0], t.box[1], t.box[2], t.box[3]);
        // A 4-digit group of a longer number is never kept on its own: a suspect around it with more digits, or a
        // digit group right beside it on its row.
        for (Reading r : readings.values()) {
            List<PageWord> at = r.page().wordsAt(place);
            if (at.isEmpty()) continue;
            int d = digits(String.join("", at.stream().map(PageWord::text).toList()));
            for (Suspect s : suspects) {
                if (share(t.box, s.box) < 0.5) continue;
                for (String read : s.read.values()) if (digits(read) > d) return null;
            }
            for (PageWord w : r.words()) {
                if (at.contains(w) || Math.abs(w.top() - at.get(0).top()) > at.get(0).height() / 2) continue;
                double gapL = at.get(0).left() - (w.left() + w.width()), gapR = w.left() - (at.get(at.size() - 1).left()
                        + at.get(at.size() - 1).width());
                boolean beside = (gapL >= 0 && gapL < at.get(0).height()) || (gapR >= 0 && gapR < at.get(0).height());
                if (beside && w.text().replaceAll("[-\\s]", "").matches("\\d{2,}")) return null;
            }
        }
        List<EntityType> kinds = itemKind != null ? List.of(itemKind) : KINDS;
        // No own label of the kind (any reading), and no check passing with no other label. 0329d: no own label of
        // any sensitive kind.
        for (EntityType k : RULES_D ? KINDS : kinds) if (proof(k, t, readings) != null) return null;
        for (var e : readings.entrySet()) {
            PageWords page = e.getValue().page();
            List<PageWord> at = page.wordsAt(place);
            if (at.isEmpty()) continue;
            String text = String.join(" ", at.stream().map(PageWord::text).toList());
            for (EntityType k : kinds) {
                if (OwnLabelRule.shapeOf(k, text, TODAY) == ValueShape.MASKED) return "MASKED:" + k + "@" + e.getKey();
                if (OwnLabelRule.otherLabel(k, page, place, TODAY) != null) return "OTHER_LABEL:" + k + "@" + e.getKey();
                if (k == EntityType.DATE_OF_BIRTH && DateRole.hasRole(page, place)) return "DATE_ROLE@" + e.getKey();
            }
        }
        return null;
    }

    static void decide(Map<String, String> opt, String set, JsonNode doc, int page, String key,
                       Map<String, Reading> readings, Path suspectsFile, Path out, Map<String, Integer> counts,
                       List<EntityType> kindsOn) throws Exception {
        Path askedFile = out.resolve(key + ".asked.json");
        if (!Files.exists(askedFile)) return;
        List<Suspect> list = loadSuspects(suspectsFile);
        Map<Integer, Suspect> byIdS = new LinkedHashMap<>();
        for (Suspect s : list) byIdS.put(s.id, s);
        JsonNode answer = answerOf(Path.of(opt.get("--answers")).resolve(set), key + ".C1.json");
        Map<Integer, JsonNode> byId = new LinkedHashMap<>();
        if (answer != null) for (JsonNode a : answer.path("answers")) byId.putIfAbsent(a.path("id").asInt(-1), a);
        List<Map<String, Object>> items = new ArrayList<>();
        for (JsonNode it : JSON.readTree(askedFile.toFile()).path("items")) {
            Map<String, Object> d = new LinkedHashMap<>();
            JsonNode b = it.get("box");
            Suspect t = new Suspect();
            t.box = new double[] {b.get(0).asDouble(), b.get(1).asDouble(), b.get(2).asDouble(), b.get(3).asDouble()};
            List<Integer> ids = new ArrayList<>();
            for (JsonNode id : it.path("ids")) ids.add(id.asInt());
            for (int id : ids) if (byIdS.get(id) != null && byIdS.get(id).zoneKind != null) t.zoneKind = byIdS.get(id).zoneKind;
            EntityType itemKind = it.hasNonNull("kind") ? EntityType.valueOf(it.get("kind").asString()) : null;
            d.put("finding", it.path("finding").asString(""));
            d.put("kind", itemKind == null ? null : itemKind.name());
            d.put("reason", it.path("reason").asString(""));
            d.put("box", t.box);
            d.put("ids", ids);
            String outcome = "PERSON", why;
            List<String> said = new ArrayList<>();
            EntityType named = null;
            boolean allNotSensitive = !ids.isEmpty(), anyMissing = false, anyUnreadable = false;
            for (int id : ids) {
                JsonNode a = byId.get(id);
                if (a == null) { anyMissing = true; allNotSensitive = false; continue; }
                String k = a.path("kind").asString("");
                said.add(k);
                String low = k.toLowerCase(Locale.ROOT);
                if (low.contains("unreadable")) { anyUnreadable = true; allNotSensitive = false; }
                else if (low.contains("not_sensitive") || low.contains("not sensitive")) { }
                else if (RULES_D && kindOf(k) == null) { d.put("clerkOther", k); } // 0329d: a named non-sensitive kind tries the keep proof
                else { allNotSensitive = false; if (named == null) named = kindOf(k); if (kindOf(k) == null) d.put("clerkOther", k); }
            }
            d.put("clerk", said);
            if (ids.isEmpty()) why = "NO_SUSPECT_THERE";
            else if (answer == null) why = "NO_ANSWER";
            else if (anyMissing) why = "NOT_ANSWERED";
            else if (anyUnreadable) why = "UNREADABLE";
            else if (named != null) {
                d.put("clerkKind", named.name());
                // Design chat 12 Dec 10:12: the value's own shape decides its kind (a 9xx number is an ITIN, as the
                // product's ninesAreItins), then the label; covered only when that kind is switched on.
                if (RULES_D) {
                    ValuePlace place = ValuePlace.ofBox(t.box[0], t.box[1], t.box[2], t.box[3]);
                    for (Reading r : readings.values()) {
                        List<PageWord> at = r.page().wordsAt(place);
                        if (at.isEmpty()) continue;
                        EntityType byShape = OwnLabelRule.kindOfValue(named,
                                String.join(" ", at.stream().map(PageWord::text).toList()));
                        if (byShape != null && byShape != named) { d.put("kindByShape", byShape.name()); named = byShape; break; }
                    }
                }
                if (!kindsOn.contains(named)) why = "KIND_OFF:" + named;
                else {
                    String p = proof(named, t, readings);
                    if (p != null) { outcome = "COVER"; why = p; } else why = "NO_PROOF:" + named;
                }
            } else if (allNotSensitive) {
                String p = notSensitiveProof(itemKind, t, list, readings);
                if (p != null) { outcome = "KEEP"; why = p; } else why = "KEEP_NO_PROOF";
            } else why = "KIND_NOT_COVERED";
            d.put("outcome", outcome);
            d.put("why", why);
            items.add(d);
            counts.merge(outcome, 1, Integer::sum);
        }
        Map<String, Object> pageOut = new LinkedHashMap<>();
        pageOut.put("file", doc.get("file").asString());
        pageOut.put("folder", doc.get("folder").asString());
        pageOut.put("page", page);
        pageOut.put("answered", answer != null);
        pageOut.put("items", items);
        Files.writeString(out.resolve(key + (RULES_D ? ".D1" : ".C1") + ".decisions.json"), JSON.writeValueAsString(pageOut));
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
        /** 0329c: the round's placed DETECTED findings (what the product asks a person), by file and page. */
        static Map<String, List<Map<String, Object>>> asked(Path sql) throws Exception {
            Map<String, String> fileOf = new LinkedHashMap<>();
            Map<String, List<Map<String, Object>>> out = new LinkedHashMap<>();
            List<String> docCols = null, findCols = null;
            String table = null;
            for (String l : Files.readAllLines(sql)) {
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
                    if (left.equals("\\N") || !v[findCols.indexOf("status")].equals("DETECTED")) continue;
                    String file = fileOf.get(v[findCols.indexOf("document_id")]);
                    if (file == null) continue;
                    Map<String, Object> f = new LinkedHashMap<>();
                    f.put("finding", v[findCols.indexOf("id")]);
                    f.put("kind", v[findCols.indexOf("entity_type")]);
                    f.put("reason", v[findCols.indexOf("person_reason")]);
                    f.put("box", new double[] {Double.parseDouble(left), Double.parseDouble(v[findCols.indexOf("bbox_top")]),
                            Double.parseDouble(v[findCols.indexOf("bbox_width")]),
                            Double.parseDouble(v[findCols.indexOf("bbox_height")])});
                    out.computeIfAbsent(file + "#" + v[findCols.indexOf("page_number")], k -> new ArrayList<>()).add(f);
                }
            }
            return out;
        }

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
