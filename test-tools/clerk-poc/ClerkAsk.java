// 0329 AI-first PoC, step 1 (GPU): ask the vision model, as a clerk, about every page of a set, and keep its raw answer.
// Plan and bar: docs/work/0329-ai-first-poc.md (design chat OK 10 Dec 10:15). Script only, no product change.
//
// Each page is rendered as the product renders a page for vision (PdfPageImageAdapter without Tesseract: the page as
// is, long side VisionModelPort.IMAGE_LONG_SIDE = 1400), sent image first then the prompt (as task 0153), temperature
// 0, the product's answer budget (4096 tokens), no JSON schema. One answer per page per variant; nothing is retried
// except a transport failure (twice, as the product). Grounding, decisions and scoring are step 2 (on CPU, from these
// files). Writes <out>/<set>/<relative pdf path>.p<page>.<variant>.json; a page whose file exists is skipped (resume).
// Prints counts and times only, never a value. Made-up documents only.
//
// java -cp '<round-13 libs>/*' ClerkAsk.java --in <set dir> --set <name> --out <dir> --variant V1|V3
//      [--url http://127.0.0.1:11434] [--model qwen3-vl:8b-instruct] [--parallel 1]
import com.securedoc.platform.application.port.out.VisionModelPort;
import com.securedoc.platform.infrastructure.extraction.PdfPageImageAdapter;
import org.apache.pdfbox.Loader;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Stream;

public class ClerkAsk {

    /** 0329b: the page's suspects (Proof.java suspects) as lines "id [x0,y0,x1,y1] characters", one per suspect. */
    static String suspectList(String dir, String set, Path pdf, int page, ObjectMapper json) throws Exception {
        Path f = Path.of(dir).resolve(set).resolve(pdf.getFileName() + ".p" + page + ".suspects.json");
        StringBuilder out = new StringBuilder();
        if (!Files.exists(f)) return "(none)";
        for (JsonNode s : json.readTree(f.toFile())) {
            JsonNode b = s.get("box");
            double l = b.get(0).asDouble(), t = b.get(1).asDouble(), w = b.get(2).asDouble(), h = b.get(3).asDouble();
            JsonNode read = s.get("read");
            String text = read.has("doctr") ? read.get("doctr").asString() : read.has("tesseract")
                    ? read.get("tesseract").asString() : read.properties().iterator().next().getValue().asString();
            out.append(s.get("id").asInt()).append(" [").append(Math.round(l * 1000)).append(',')
                    .append(Math.round(t * 1000)).append(',').append(Math.round((l + w) * 1000)).append(',')
                    .append(Math.round((t + h) * 1000)).append("] ").append(text.replace('\n', ' ')).append('\n');
        }
        return out.length() == 0 ? "(none)" : out.toString().strip();
    }

    /** Variant A, "clerk" (the plan's wording, fixed before any run). */
    static final String CLERK = """
            You are an expert document clerk. Read the whole page, including text printed sideways or upside down, \
            handwriting, stamps and margins. List every value that identifies a person or an account: social security \
            number, ITIN, date of birth, driver's licence, passport, national ID, bank account, routing number, card \
            number, card security code, phone, e-mail, address, name. For each, give: "kind", "value" (exactly the \
            characters printed), "reason" (the label or sentence that tells you what it is, quoted), "box" \
            [x0,y0,x1,y1] on the 0-1000 scale. Also list values that look sensitive but are not (a contract number, a \
            reference, a business's number, a date that is not a birth date), with "kind": "not_sensitive" and the \
            reason. If part of the page cannot be read, say where ("unreadable", box). Answer only JSON: \
            {"items":[...],"unreadable":[...]}.""";

    /** Variant B, "checklist" (V3): the same asks, one kind at a time. Fixed before any run (11 Dec). */
    static final String CHECKLIST = """
            You are an expert document clerk. Read the whole page, including text printed sideways or upside down, \
            handwriting, stamps and margins. Go through this checklist one kind at a time, and for each kind list \
            every value of that kind printed on the page:
            1. social security number (and ITIN)
            2. date of birth
            3. driver's licence number
            4. passport number
            5. national ID number
            6. bank account number
            7. bank routing number
            8. card number
            9. card security code
            10. phone number
            11. e-mail address
            12. postal address
            13. person's name
            For each value give: "kind", "value" (exactly the characters printed), "reason" (the label or sentence \
            that tells you what it is, quoted), "box" [x0,y0,x1,y1] on the 0-1000 scale. Then list values that look \
            like one of these kinds but are not (a contract number, a reference, a business's number, a date that is \
            not a birth date), with "kind": "not_sensitive" and the reason. If part of the page cannot be read, say \
            where ("unreadable", box). Answer only JSON: {"items":[...],"unreadable":[...]}.""";

    /** 0329b, variant S1: V1's clerk wording, then the suspect list to answer item by item (plan, fixed 11 Dec). */
    static final String SUSPECTS = """
            You are an expert document clerk. Read the whole page, including text printed sideways or upside down, \
            handwriting, stamps and margins. The kinds that matter: social security number, ITIN, date of birth, \
            driver's licence, passport, national ID, bank account, routing number, card number, card security code, \
            credit score, PIN.
            Here is the list of every number our readers found on this page, with its place [x0,y0,x1,y1] on the 0-1000 \
            scale and the characters as read:
            %s
            For each id, answer: "kind" and "reason" (the label or sentence that tells you what it is, quoted); or \
            "kind": "not_sensitive" and "reason"; or "kind": "unreadable". Then list any sensitive value you see that is \
            not in the list, with "kind", "value" (exactly the characters printed), "reason" and "box". If part of the \
            page cannot be read, say where. Answer only JSON: \
            {"answers":[{"id":1,"kind":"...","reason":"..."}],"more":[...],"unreadable":[...]}.""";

    /** 0329c, variant C1: only the ids the product would ask a person about; a quote for every answer (plan, OK 12 Dec 04:05). */
    static final String ASKED = """
            You are an expert document clerk. Read the whole page, including text printed sideways or upside down, \
            handwriting, stamps and margins. The kinds that matter: social security number, ITIN, date of birth, \
            driver's licence, passport, national ID, bank account, routing number, card number, card security code, \
            credit score, PIN.
            Here is the list of every number our readers found on this page, with its place [x0,y0,x1,y1] on the 0-1000 \
            scale and the characters as read; the ones marked * are the ones we ask you about:
            %s
            Answer only for ids %s. For each, give "kind" and "reason", where the reason is the label or words printed \
            on the page that tell you what it is, quoted exactly; or "kind": "not_sensitive" and "reason", also the \
            printed label or words that show it is not sensitive, quoted exactly; or "kind": "unreadable". Answer only \
            JSON: {"answers":[{"id":1,"kind":"...","reason":"..."}]}.""";

    /** 0329c: the ids asked on this page (from Proof.java mode asked), or none. */
    static List<Integer> askedIds(String dir, String set, Path pdf, int page, ObjectMapper json) throws Exception {
        Path f = Path.of(dir).resolve(set).resolve(pdf.getFileName() + ".p" + page + ".asked.json");
        List<Integer> ids = new ArrayList<>();
        if (Files.exists(f)) for (JsonNode id : json.readTree(f.toFile()).path("ids")) ids.add(id.asInt());
        return ids;
    }

    static String markedList(String list, List<Integer> asked) {
        StringBuilder out = new StringBuilder();
        for (String line : list.split("\n")) {
            int sp = line.indexOf(' ');
            boolean marked = sp > 0 && line.substring(0, sp).matches("\\d+") && asked.contains(Integer.parseInt(line.substring(0, sp)));
            out.append(marked ? "*" : " ").append(line).append('\n');
        }
        return out.toString().stripTrailing();
    }

    static final int ANSWER_TOKENS = 4096;
    static final Duration TIMEOUT = Duration.ofSeconds(300);

    public static void main(String[] args) throws Exception {
        Map<String, String> opt = new LinkedHashMap<>();
        for (int i = 0; i + 1 < args.length; i += 2) opt.put(args[i], args[i + 1]);
        Path in = Path.of(opt.get("--in"));
        String set = opt.get("--set");
        Path out = Path.of(opt.get("--out")).resolve(set);
        String variant = opt.getOrDefault("--variant", "V1");
        String prompt = switch (variant) {
            case "V1" -> CLERK;
            case "V3" -> CHECKLIST;
            case "S1" -> SUSPECTS;
            case "C1" -> ASKED;
            default -> throw new IllegalArgumentException("variant V1, V3, S1 or C1 (V2 needs the turned crops: not here)");
        };
        URI chat = URI.create(opt.getOrDefault("--url", "http://127.0.0.1:11434").replaceAll("/+$", "")
                + "/v1/chat/completions");
        String model = opt.getOrDefault("--model", "qwen3-vl:8b-instruct");
        int parallel = Integer.parseInt(opt.getOrDefault("--parallel", "1"));

        List<Path> pdfs;
        try (Stream<Path> walk = Files.walk(in)) {
            pdfs = walk.filter(p -> p.toString().toLowerCase().endsWith(".pdf")).sorted().toList();
        }
        List<Object[]> pages = new ArrayList<>();
        for (Path pdf : pdfs) {
            int n;
            try (var doc = Loader.loadPDF(pdf.toFile())) {
                n = doc.getNumberOfPages();
            }
            for (int p = 1; p <= n; p++) {
                // C1 asks only pages with an asked item.
                if (variant.equals("C1") && askedIds(opt.get("--suspects"), set, pdf, p, new ObjectMapper()).isEmpty()) continue;
                pages.add(new Object[] {pdf, p});
            }
        }
        System.out.printf("%s %s: %d documents, %d pages, parallel %d, model %s%n", set, variant, pdfs.size(),
                pages.size(), parallel, model);

        ObjectMapper json = new ObjectMapper();
        HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10))
                .version(HttpClient.Version.HTTP_1_1).build();
        PdfPageImageAdapter render = new PdfPageImageAdapter();
        AtomicInteger done = new AtomicInteger(), skipped = new AtomicInteger(), failed = new AtomicInteger();
        long started = System.nanoTime();
        ExecutorService pool = Executors.newFixedThreadPool(parallel);
        List<Future<?>> work = new ArrayList<>();
        for (Object[] job : pages) {
            Path pdf = (Path) job[0];
            int page = (Integer) job[1];
            Path target = out.resolve(in.relativize(pdf) + ".p" + page + "." + variant + ".json");
            if (Files.exists(target)) {
                skipped.incrementAndGet();
                continue;
            }
            work.add(pool.submit(() -> {
                Map<String, Object> record = new LinkedHashMap<>();
                record.put("set", set);
                record.put("file", in.relativize(pdf).toString().replace('\\', '/'));
                record.put("page", page);
                record.put("variant", variant);
                record.put("model", model);
                try {
                    com.securedoc.platform.application.port.out.PageImagePort.PageImage image;
                    try (InputStream pdfIn = new FileInputStream(pdf.toFile())) {
                        image = render.render(pdfIn, page, VisionModelPort.IMAGE_LONG_SIDE);
                    }
                    record.put("imageWidth", image.width());
                    record.put("imageHeight", image.height());
                    Map<String, Object> body = new LinkedHashMap<>();
                    body.put("model", model);
                    body.put("stream", false);
                    body.put("temperature", 0);
                    body.put("max_tokens", ANSWER_TOKENS);
                    body.put("messages", List.of(Map.of("role", "user", "content", List.of(
                            Map.of("type", "image_url", "image_url", Map.of("url",
                                    "data:image/png;base64," + Base64.getEncoder().encodeToString(image.png()))),
                            Map.of("type", "text", "text", variant.equals("S1")
                                    ? prompt.formatted(suspectList(opt.get("--suspects"), set, pdf, page, json))
                                    : variant.equals("C1") ? prompt.formatted(
                                            markedList(suspectList(opt.get("--suspects"), set, pdf, page, json),
                                                    askedIds(opt.get("--suspects"), set, pdf, page, json)),
                                            askedIds(opt.get("--suspects"), set, pdf, page, json).toString()
                                                    .replaceAll("[\\[\\]]", ""))
                                    : prompt)))));
                    HttpRequest request = HttpRequest.newBuilder(chat).timeout(TIMEOUT)
                            .header("Content-Type", "application/json")
                            .POST(HttpRequest.BodyPublishers.ofByteArray(json.writeValueAsBytes(body))).build();
                    HttpResponse<String> answer = null;
                    long t0 = System.nanoTime();
                    for (int attempt = 1; attempt <= 2; attempt++) {
                        try {
                            answer = http.send(request, HttpResponse.BodyHandlers.ofString());
                            break;
                        } catch (java.io.IOException transport) {
                            if (attempt == 2) throw transport;
                        }
                    }
                    record.put("millis", (System.nanoTime() - t0) / 1_000_000);
                    record.put("status", answer.statusCode());
                    if (answer.statusCode() == 200) {
                        JsonNode root = json.readTree(answer.body());
                        record.put("content", root.path("choices").path(0).path("message").path("content").asString(""));
                        record.put("finish", root.path("choices").path(0).path("finish_reason").asString(""));
                        record.put("promptTokens", root.path("usage").path("prompt_tokens").asInt(0));
                        record.put("answerTokens", root.path("usage").path("completion_tokens").asInt(0));
                    } else {
                        failed.incrementAndGet();
                    }
                } catch (Exception e) {
                    record.put("error", e.getClass().getSimpleName());
                    failed.incrementAndGet();
                }
                try {
                    Files.createDirectories(target.getParent());
                    Files.writeString(target, json.writeValueAsString(record));
                } catch (Exception e) {
                    throw new RuntimeException(e);
                }
                int d = done.incrementAndGet();
                if (d % 25 == 0) {
                    System.out.printf("%s %s: %d asked, %d failed, %.0f s%n", set, variant, d, failed.get(),
                            (System.nanoTime() - started) / 1e9);
                }
            }));
        }
        for (Future<?> f : work) f.get();
        pool.shutdown();
        System.out.printf("%s %s done: %d asked, %d already there, %d failed, %.0f s%n", set, variant, done.get(),
                skipped.get(), failed.get(), (System.nanoTime() - started) / 1e9);
    }
}
