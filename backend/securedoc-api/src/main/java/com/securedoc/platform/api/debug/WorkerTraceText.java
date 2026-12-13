package com.securedoc.platform.api.debug;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Task 0350 (owner 13 Dec 10:27-10:50): one page's worker trace as plain text, a section per worker in line order, one
 * fixed line per event so the scorer can read it ({@code VERB key=value ...}, text in double quotes with {@code \"}
 * escaped, boxes as page fractions {@code x0,y0,w,h} from the top left). The AI answers are kept verbatim between
 * {@code BEGIN-ANSWER} and {@code END-ANSWER}, never parsed. Built from the development debug trace's steps for the
 * page (task 0181) and the document's steps that name the page; development only, made-up sets only.
 *
 * <p>Items: a value gets one item number on its page (kind and its letters and digits, or for a picture item without
 * text its box), so PROPOSE, PROOF, DECIDE and FINAL lines of the same value carry the same number.</p>
 */
public final class WorkerTraceText {

    /** The fixed worker names (B's scorer reads them). */
    public static final List<String> WORKERS = List.of("reader-python", "reader-standard", "reader-pdf-text", "router",
            "pattern-rules", "text-ai", "labeller", "picture-ai", "merge", "clerk", "manager-rules", "manager-picture");

    /** What the header says about the run: its id and the build that ran it (owner-run passes both). */
    public record Run(String id, String build) {
        public static final Run UNKNOWN = new Run("unknown", "unknown");
    }

    private final Map<String, Integer> items = new LinkedHashMap<>();
    private int numbered;
    private final StringBuilder out = new StringBuilder();
    private List<Map<String, Object>> pageWords = List.of();

    private WorkerTraceText() {
    }

    /**
     * The page's text. {@code steps}: the page's steps in order (each {@code step} and {@code data});
     * {@code documentSteps}: the document's steps (an AI request names its pages).
     */
    public static String render(Run run, String caseRef, String file, int page, List<Map<String, Object>> steps,
                                List<Map<String, Object>> documentSteps) {
        WorkerTraceText t = new WorkerTraceText();
        t.write(run == null ? Run.UNKNOWN : run, caseRef, file, page, steps == null ? List.of() : steps,
                documentSteps == null ? List.of() : documentSteps);
        return t.out.toString();
    }

    private void write(Run run, String caseRef, String file, int page, List<Map<String, Object>> steps,
                       List<Map<String, Object>> documentSteps) {
        List<Map<String, Object>> aiRequests = new ArrayList<>();
        for (Map<String, Object> s : documentSteps) {
            if (step(s).endsWith("ai.request") && list(data(s).get("pages")).stream()
                    .anyMatch(p -> p instanceof Number n && n.intValue() == page)) aiRequests.add(s);
        }
        line("# LexaVault worker trace (task 0350). Development only, made-up test sets only.");
        line("RUN id=" + bare(run.id()) + " build=" + bare(run.build()));
        Map<String, Object> firstReading = first(steps, "reading.ocr");
        List<?> size = firstReading == null ? List.of() : list(data(firstReading).get("size"));
        line("DOC case=" + q(caseRef) + " file=" + q(file) + " page=" + page
                + (size.size() == 2 ? " size=" + size.get(0) + "x" + size.get(1) + "pt" : ""));
        versions(steps, aiRequests);

        section("readers");
        readers(steps);
        section("router");
        for (Map<String, Object> s : steps) {
            if (!step(s).equals("route")) continue;
            Map<String, Object> d = data(s);
            line("ROUTE path=" + bare(d.get("path")) + " reasons=" + joined(d.get("reasons"))
                    + kv("ocrConfidence", d.get("ocrConfidence")) + kv("signatures", d.get("signatures")));
        }
        section("pattern-rules");
        for (Map<String, Object> s : steps) {
            if (!step(s).equals("rules.found")) continue;
            for (Map<String, Object> v : maps(data(s).get("values"))) propose("pattern-rules", v);
        }
        section("text-ai");
        for (Map<String, Object> r : aiRequests) answer("text-ai", data(r));
        for (Map<String, Object> s : steps) {
            if (!step(s).equals("ai.proposals")) continue;
            for (Map<String, Object> v : maps(data(s).get("proposals"))) propose("text-ai", v);
        }
        for (Map<String, Object> s : steps) {
            if (!step(s).startsWith("ai.") || step(s).equals("ai.proposals")) continue;
            Map<String, Object> d = data(s);
            line("DROP item=" + item(str(d.get("kind")), str(d.get("value")), null) + " worker=text-ai kind="
                    + bare(d.get("kind")) + " text=" + q(d.get("value")) + " reason=" + bare(step(s).substring(3))
                    + kv("why", d.get("reason")));
        }
        section("labeller");
        for (Map<String, Object> s : steps) {
            String st = step(s);
            Map<String, Object> d = data(s);
            if (st.equals("rules.evidence")) {
                line("PROOF item=" + item(str(d.get("kind")), null, null) + " worker=labeller kind="
                        + bare(d.get("kind")) + kv("shape", d.get("shape")) + " evidence=" + q(d.get("evidence")));
            } else if (st.equals("rules.decision") || st.equals("ownLabel.proposal")) {
                line("DECIDE item=" + item(str(d.get("kind")), str(d.get("value")), boxAt(d.get("at")))
                        + " worker=labeller kind=" + bare(d.get("kind")) + " text=" + q(d.get("value"))
                        + box(boxAt(d.get("at"))) + " from=" + bare(d.get("detector")) + " outcome="
                        + outcome(d.get("decision") != null ? d.get("decision") : d.get("outcome"))
                        + " reason=" + q(d.get("outcome")));
            }
        }
        section("picture-ai");
        // Task 0356: with vision.item steps, each answered item is numbered once (by the model's kind and characters) and
        // its decision or drop that follows keeps that number, whatever kind or box words it is decided with.
        boolean answeredItems = steps.stream().anyMatch(s -> step(s).equals("vision.item"));
        Integer current = null;
        String currentText = null;
        for (Map<String, Object> s : steps) {
            String st = step(s);
            Map<String, Object> d = data(s);
            if (st.equals("vision.request")) {
                answer("picture-ai", d);
            } else if (st.equals("vision.item")) {
                current = item(str(d.get("kind")), str(d.get("text")), boxOf(d.get("box")));
                currentText = str(d.get("text"));
                proposed.putIfAbsent(current, "picture-ai");
                line("PROPOSE item=" + current + " worker=picture-ai kind=" + bare(d.get("kind")) + " text="
                        + q(d.get("text")) + box(boxOf(d.get("box"))) + kv("label", q(d.get("labelWords")))
                        + kv("checkLine", d.get("checkLine")));
            } else if (st.equals("vision.decided") && answeredItems) {
                current = null;
            } else if (st.equals("vision.decided")) {
                for (Map<String, Object> v : maps(d.get("items"))) {
                    line("PROPOSE item=" + item(str(v.get("kind")), str(v.get("text")), boxOf(v.get("box")))
                            + " worker=picture-ai kind=" + bare(v.get("kind")) + " text=" + q(v.get("text"))
                            + box(boxOf(v.get("box"))) + kv("label", q(v.get("labelWords")))
                            + kv("checkLine", v.get("checkLine")));
                }
            } else if (st.equals("vision.dropped")) {
                line("DROP" + (current == null ? "" : " item=" + current) + " worker=picture-ai kind="
                        + bare(d.get("kind")) + " reason=" + bare(d.get("dropReason")));
            } else if (st.equals("vision.proposal")) {
                Integer n = current;
                if (n != null) {
                    alias(str(d.get("kind")), currentText, n);
                    alias(str(d.get("kind")), str(d.get("wordsInBox")), n);
                }
                line("DECIDE item=" + (n != null ? n : item(str(d.get("kind")), str(d.get("wordsInBox")), boxOf(d.get("box"))))
                        + " worker=picture-ai kind=" + bare(d.get("kind")) + " text=" + q(d.get("wordsInBox"))
                        + box(boxOf(d.get("box"))) + " outcome=" + outcome(d.get("decision"))
                        + kv("label", q(d.get("labelWords"))));
            }
        }
        section("merge");
        for (Map<String, Object> s : steps) {
            if (!step(s).equals("finding")) continue;
            Map<String, Object> d = data(s);
            line("DECIDE item=" + item(str(d.get("kind")), str(d.get("value")), boxOf(d.get("box")))
                    + " worker=merge kind=" + bare(d.get("kind")) + " text=" + q(d.get("value"))
                    + box(boxOf(d.get("box"))) + " outcome=" + outcome(d.get("decision"))
                    + " from=" + bare(d.get("detector")) + kv("label", q(d.get("labelWords"))));
        }
        section("clerk");
        clerk(steps);
        section("manager");
        for (Map<String, Object> s : steps) {
            String st = step(s);
            Map<String, Object> d = data(s);
            if (st.startsWith("finalCheck.") && st.endsWith(".result")) {
                line("CHECK worker=manager-rules" + kv("moment", d.get("moment")) + kv("held", d.get("held"))
                        + kv("readAgain", d.get("readAgain")) + kv("checkedByAPerson", d.get("checkedByAPerson")));
            } else if (st.startsWith("finalCheck.") && st.contains("vision") && d.get("rawAnswer") != null) {
                answer("manager-picture", d);
            } else if (st.startsWith("finalCheck.") && (st.endsWith(".held") || st.endsWith("Held"))) {
                line("HOLD worker=manager-rules kind=" + bare(d.get("kind")) + box(boxOf(d.get("box")))
                        + kv("reason", d.get("reason")));
            }
        }
        section("final");
        java.util.Set<Integer> written = new java.util.HashSet<>();
        for (Map.Entry<String, Integer> e : items.entrySet()) {
            if (!written.add(e.getValue())) continue; // a second name of the same item (alias)
            String last = lastOutcome(e.getValue());
            line("FINAL item=" + e.getValue() + " key=" + q(e.getKey()) + " outcome=" + (last == null ? "none" : last));
        }
        // Task 0356 (design chat 13 Dec 15:00): every proposal ends in a decision or a drop; one that doesn't is named.
        for (Map.Entry<Integer, String> p : proposed.entrySet()) {
            if (lastOutcome(p.getKey()) == null) line("LOST item=" + p.getKey() + " worker=" + p.getValue());
        }
    }

    private void versions(List<Map<String, Object>> steps, List<Map<String, Object>> aiRequests) {
        Set<String> seen = new LinkedHashSet<>();
        for (Map<String, Object> s : steps) {
            Map<String, Object> d = data(s);
            if (step(s).equals("reading.service")) {
                seen.add("VERSION worker=reader-python engine=" + q(d.get("engine")) + " version=" + q(d.get("engineVersion")));
            } else if (step(s).equals("vision.request")) {
                seen.add("VERSION worker=picture-ai model=" + q(d.get("model")));
            } else if (step(s).equals("clerk.question")) {
                seen.add("VERSION worker=clerk profile=" + q(d.get("profile")));
            }
        }
        for (Map<String, Object> r : aiRequests) {
            Map<String, Object> d = data(r);
            seen.add("VERSION worker=text-ai model=" + q(d.get("model")) + " prompt=" + q(d.get("promptVersion")));
        }
        seen.forEach(this::line);
    }

    private void readers(List<Map<String, Object>> steps) {
        Set<List<?>> written = new LinkedHashSet<>();
        boolean python = steps.stream().anyMatch(s -> step(s).equals("reading.service"));
        for (Map<String, Object> s : steps) {
            String st = step(s);
            if (!st.endsWith("reading.ocr") && !st.endsWith("reading.finishedTextLayer") && !st.endsWith("reading.text")) {
                continue;
            }
            Map<String, Object> d = data(s);
            List<Map<String, Object>> words = maps(d.get("words"));
            if (pageWords.isEmpty() && !st.startsWith("finalCheck.")) pageWords = words;
            String worker = "NATIVE_PDF_TEXT".equals(str(d.get("source"))) ? "reader-pdf-text"
                    : python ? "reader-python" : "reader-standard";
            line("READ worker=" + worker + " step=" + bare(st) + " source=" + bare(d.get("source"))
                    + kv("confidence", d.get("sourceConfidence")) + " words=" + words.size());
            List<Object> key = new ArrayList<>();
            for (Map<String, Object> w : words) key.add(w.get("text") + "@" + w.get("box"));
            if (!written.add(key)) {
                line("SAME-WORDS-AS-ABOVE worker=" + worker);
                continue;
            }
            for (Map<String, Object> w : words) {
                line("WORD worker=" + worker + " text=" + q(w.get("text")) + kv("conf", w.get("confidence"))
                        + box(boxOf(w.get("box"))));
            }
        }
    }

    private void clerk(List<Map<String, Object>> steps) {
        Map<Integer, String> suspectText = new LinkedHashMap<>();
        Map<Integer, List<?>> suspectBox = new LinkedHashMap<>();
        for (Map<String, Object> s : steps) {
            String st = step(s);
            Map<String, Object> d = data(s);
            if (st.endsWith("clerk.question")) {
                for (Map<String, Object> x : maps(d.get("suspects"))) {
                    int id = ((Number) x.get("id")).intValue();
                    suspectText.put(id, str(x.get("text")));
                    suspectBox.put(id, boxOf(x.get("box")));
                    line("SUSPECT worker=clerk id=" + id + " source=" + bare(x.get("source")) + " text="
                            + q(x.get("text")) + box(boxOf(x.get("box"))));
                }
                for (Object a : list(d.get("asked"))) {
                    int id = ((Number) a).intValue();
                    line("ASK worker=clerk suspect=" + id + " text=" + q(suspectText.get(id)));
                }
            } else if (st.endsWith("clerk.reply")) {
                if (d.get("rawAnswer") != null) answer("clerk", d);
                line("REPLY worker=clerk answered=" + bare(d.get("answered")) + kv("reasonCode", d.get("reasonCode")));
                for (Map<String, Object> a : maps(d.get("answers"))) {
                    line("ANSWER worker=clerk suspect=" + bare(a.get("id")) + " kind=" + q(a.get("kind"))
                            + " reason=" + q(a.get("reason")));
                }
            } else if (st.endsWith("clerk.decision")) {
                List<?> place = boxOf(d.get("box"));
                line("DECIDE item=" + item(str(d.get("itemKind")), str(d.get("text")), place) + " worker=clerk kind="
                        + bare(d.get("itemKind")) + box(place) + " outcome=" + outcome(d.get("outcome"))
                        + " reason=" + bare(d.get("why")) + kv("answerKind", d.get("answerKind")));
            }
        }
    }

    private void propose(String worker, Map<String, Object> v) {
        List<?> place = boxOf(v.get("box")) != null ? boxOf(v.get("box")) : boxAt(v.get("at"));
        line("PROPOSE item=" + item(str(v.get("kind")), str(v.get("value")), place) + " worker=" + worker + " kind="
                + bare(v.get("kind")) + " text=" + q(v.get("value")) + box(place)
                + kv("confidence", v.get("confidence")) + kv("from", v.get("detector")));
    }

    private void answer(String worker, Map<String, Object> d) {
        line("BEGIN-ANSWER worker=" + worker + kv("model", q(d.get("model"))) + kv("status", d.get("status"))
                + kv("millis", d.get("millis")));
        String raw = str(d.get("rawAnswer"));
        if (raw != null) for (String l : raw.split("\\R", -1)) line(l);
        line("END-ANSWER worker=" + worker);
    }

    /** The item number of a value on this page: by kind and its letters and digits; without text, by its box. */
    private int item(String kind, String text, List<?> box) {
        String letters = text == null ? "" : text.toUpperCase(Locale.ROOT).replaceAll("[^A-Z0-9]", "");
        String key = !letters.isEmpty() ? kind + ":" + letters
                : box != null ? kind + "@" + box.stream().map(n -> String.format(Locale.ROOT, "%.2f",
                        ((Number) n).doubleValue())).reduce((a, b) -> a + "," + b).orElse("")
                : kind + ":?";
        return items.computeIfAbsent(key, k -> ++numbered);
    }

    private final Map<Integer, String> outcomes = new LinkedHashMap<>();
    /** Task 0356: each proposed item and the worker that first proposed it. */
    private final Map<Integer, String> proposed = new LinkedHashMap<>();

    /** Task 0356: another name (kind and characters) for an item already numbered. */
    private void alias(String kind, String text, int item) {
        String letters = text == null ? "" : text.toUpperCase(Locale.ROOT).replaceAll("[^A-Z0-9]", "");
        if (!letters.isEmpty()) items.putIfAbsent(kind + ":" + letters, item);
    }

    private String lastOutcome(int item) {
        return outcomes.get(item);
    }

    private void line(String s) {
        out.append(s).append('\n');
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("^DECIDE item=(\\d+) .* outcome=(\\w+)").matcher(s);
        if (m.find()) outcomes.put(Integer.parseInt(m.group(1)), m.group(2));
        java.util.regex.Matcher drop = java.util.regex.Pattern.compile("^DROP item=(\\d+) ").matcher(s);
        if (drop.find()) outcomes.put(Integer.parseInt(drop.group(1)), "drop");
        java.util.regex.Matcher proposal = java.util.regex.Pattern.compile("^PROPOSE item=(\\d+) worker=(\\S+)").matcher(s);
        if (proposal.find()) proposed.putIfAbsent(Integer.parseInt(proposal.group(1)), proposal.group(2));
    }

    private void section(String name) {
        out.append('\n');
        line("== " + name);
    }

    /** The box of the page's first reading's words that the text offsets {@code at} touch. */
    private List<?> boxAt(Object at) {
        List<?> a = list(at);
        if (a.size() != 2 || pageWords.isEmpty()) return null;
        int start = ((Number) a.get(0)).intValue();
        int end = ((Number) a.get(1)).intValue();
        double x0 = Double.MAX_VALUE, y0 = Double.MAX_VALUE, x1 = -1, y1 = -1;
        for (Map<String, Object> w : pageWords) {
            List<?> wa = list(w.get("at"));
            List<?> b = boxOf(w.get("box"));
            if (wa.size() != 2 || b == null) continue;
            if (((Number) wa.get(0)).intValue() < end && start < ((Number) wa.get(1)).intValue()) {
                double l = ((Number) b.get(0)).doubleValue(), t = ((Number) b.get(1)).doubleValue();
                x0 = Math.min(x0, l);
                y0 = Math.min(y0, t);
                x1 = Math.max(x1, l + ((Number) b.get(2)).doubleValue());
                y1 = Math.max(y1, t + ((Number) b.get(3)).doubleValue());
            }
        }
        return x1 < 0 ? null : List.of(x0, y0, x1 - x0, y1 - y0);
    }

    static String outcome(Object decision) {
        String d = decision == null ? "" : decision.toString().toUpperCase(Locale.ROOT);
        if (d.startsWith("OUTCOME[DECISION=")) d = d.substring("OUTCOME[DECISION=".length());
        if (d.startsWith("COVER") || d.startsWith("CONFIRM")) return "cover";
        if (d.startsWith("KEEP") || d.startsWith("DISMISS")) return "keep";
        if (d.startsWith("DROP")) return "drop";
        if (d.startsWith("PERSON") || d.startsWith("REVIEW") || d.startsWith("HOLD") || d.startsWith("ASK")) {
            return "review";
        }
        return d.isEmpty() ? "none" : d.toLowerCase(Locale.ROOT).replaceAll("[^a-z_]", "");
    }

    private static List<?> boxOf(Object value) {
        List<?> b = list(value);
        return b.size() == 4 && b.stream().allMatch(n -> n instanceof Number) ? b : null;
    }

    private static String box(List<?> b) {
        if (b == null) return "";
        StringBuilder s = new StringBuilder(" box=");
        for (int i = 0; i < 4; i++) {
            if (i > 0) s.append(',');
            s.append(String.format(Locale.ROOT, "%.4f", ((Number) b.get(i)).doubleValue()));
        }
        return s.toString();
    }

    private static String kv(String key, Object value) {
        return value == null || value.toString().isEmpty() || "\"\"".equals(value) ? "" : " " + key + "=" + value;
    }

    /** A value in double quotes, with {@code "} and {@code \} escaped and line breaks as {@code \n}. */
    static String q(Object value) {
        if (value == null) return "\"\"";
        return "\"" + value.toString().replace("\\", "\\\\").replace("\"", "\\\"").replace("\r", "")
                .replace("\n", "\\n") + "\"";
    }

    /** A value with no spaces (a code or a number); anything else is quoted. */
    static String bare(Object value) {
        String s = value == null ? "none" : value.toString();
        return s.matches("[A-Za-z0-9_.:+/-]+") ? s : q(s);
    }

    private static String joined(Object value) {
        List<?> l = list(value);
        return l.isEmpty() ? "none" : String.join(",", l.stream().map(String::valueOf).toList());
    }

    private static String step(Map<String, Object> s) {
        return String.valueOf(s.get("step"));
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> data(Map<String, Object> s) {
        return s.get("data") instanceof Map<?, ?> m ? (Map<String, Object>) m : Map.of();
    }

    private static Map<String, Object> first(List<Map<String, Object>> steps, String name) {
        return steps.stream().filter(s -> step(s).equals(name)).findFirst().orElse(null);
    }

    private static List<?> list(Object value) {
        return value instanceof List<?> l ? l : List.of();
    }

    @SuppressWarnings("unchecked")
    private static List<Map<String, Object>> maps(Object value) {
        List<Map<String, Object>> out = new ArrayList<>();
        for (Object o : list(value)) if (o instanceof Map<?, ?> m) out.add((Map<String, Object>) m);
        return out;
    }

    private static String str(Object value) {
        return value == null ? null : value.toString();
    }
}
