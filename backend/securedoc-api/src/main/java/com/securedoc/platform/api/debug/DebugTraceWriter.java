package com.securedoc.platform.api.debug;

import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.SerializationFeature;
import tools.jackson.databind.json.JsonMapper;
import com.securedoc.platform.application.debug.DebugTrace;

import javax.imageio.ImageIO;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;

/**
 * Task 0181: writes the development debug trace to {@code <root>/<case>/<file>/page-<n>/}: {@code trace.json} (every
 * job of the document adds to it), {@code trace.md} (the same, to read), the page pictures ({@code routed.png},
 * {@code straightened.png}) and {@code boxes.png} (the page with every box labelled). What belongs to the whole
 * document (page 0) goes to {@code <case>/<file>/document/}. Development only (local profile, see
 * {@link DebugTraceSetup}); the page-replay tool writes its bundles with it too.
 */
public final class DebugTraceWriter implements DebugTrace.Sink {

    private static final ObjectMapper JSON = JsonMapper.builderWithJackson2Defaults()
            .enable(SerializationFeature.INDENT_OUTPUT).build();
    private static final ObjectMapper LINE = JsonMapper.builderWithJackson2Defaults().build();
    private static final Object LOCK = new Object();

    /** Task 0350 (design chat 13 Dec 13:42): the worker trace's page picture is a JPEG at most this wide. */
    static final int PICTURE_WIDTH = 1400;

    private final Path root;
    private final WorkerTraceText.Run run;
    private final java.util.function.Predicate<String> fullCase;

    public DebugTraceWriter(Path root) {
        this(root, WorkerTraceText.Run.UNKNOWN);
    }

    /** Task 0350: {@code run} names the run and its build in each page's worker trace. */
    public DebugTraceWriter(Path root, WorkerTraceText.Run run) {
        this(root, run, ALL_CASES);
    }

    /** The full bundle for every case (the 0181 debug trace). */
    public static final String ALL_CASES = "*";

    /**
     * Task 0350 (design chat 13 Dec 13:42): {@code fullCases} names the cases that get the full 0181 bundle
     * ({@code *} every case; {@code none} or empty no case; else a comma list of case references). Every other case
     * keeps only each page's {@code trace.json} (the worker trace is made from it) and the worker trace itself.
     */
    public DebugTraceWriter(Path root, WorkerTraceText.Run run, String fullCases) {
        this.root = root.toAbsolutePath().normalize();
        this.run = run == null ? WorkerTraceText.Run.UNKNOWN : run;
        this.fullCase = fullCasesOf(fullCases);
    }

    static java.util.function.Predicate<String> fullCasesOf(String fullCases) {
        String value = fullCases == null ? "" : fullCases.trim();
        if (value.equals(ALL_CASES)) return c -> true;
        if (value.isEmpty() || value.equalsIgnoreCase("none")) return c -> false;
        java.util.Set<String> named = new java.util.HashSet<>();
        for (String c : value.split(",")) if (!c.isBlank()) named.add(c.trim());
        return named::contains;
    }

    public Path root() {
        return root;
    }

    @Override
    public void write(DebugTrace.Target target, List<DebugTrace.Entry> entries, List<DebugTrace.Image> images,
                      List<DebugTrace.Box> boxes) {
        Map<Integer, List<DebugTrace.Entry>> entriesByPage = new TreeMap<>();
        for (DebugTrace.Entry e : entries) entriesByPage.computeIfAbsent(e.page(), p -> new ArrayList<>()).add(e);
        Map<Integer, List<DebugTrace.Box>> boxesByPage = new TreeMap<>();
        for (DebugTrace.Box b : boxes) boxesByPage.computeIfAbsent(b.page(), p -> new ArrayList<>()).add(b);
        Map<Integer, List<DebugTrace.Image>> imagesByPage = new TreeMap<>();
        for (DebugTrace.Image i : images) imagesByPage.computeIfAbsent(i.page(), p -> new ArrayList<>()).add(i);
        java.util.Set<Integer> pages = new java.util.TreeSet<>();
        pages.addAll(entriesByPage.keySet());
        pages.addAll(boxesByPage.keySet());
        pages.addAll(imagesByPage.keySet());
        synchronized (LOCK) {
            for (int page : pages) {
                writePage(target, page, entriesByPage.getOrDefault(page, List.of()),
                        imagesByPage.getOrDefault(page, List.of()), boxesByPage.getOrDefault(page, List.of()));
            }
            // Task 0350: each page's worker trace, again from everything its page and its document hold now.
            java.util.Set<Integer> textPages = new java.util.TreeSet<>(pages);
            for (DebugTrace.Entry e : entriesByPage.getOrDefault(DebugTrace.DOCUMENT, List.of())) {
                if (e.data().get("pages") instanceof List<?> named) {
                    for (Object n : named) if (n instanceof Number number) textPages.add(number.intValue());
                }
            }
            textPages.remove(DebugTrace.DOCUMENT);
            for (int page : textPages) writeWorkerTrace(target, page);
        }
    }

    /**
     * Task 0350: {@code <root>/<case>/<file without .pdf>-p<n>.txt} (see {@link WorkerTraceText}) and beside it the
     * page's picture {@code -p<n>.jpg} (the routed page, else the first picture kept; at most 1,400 px wide). Never
     * fails the job.
     */
    public void writeWorkerTrace(DebugTrace.Target target, int page) {
        try {
            Path pageJson = pageFolder(target, page).resolve("trace.json");
            if (!Files.exists(pageJson)) return;
            Path documentJson = pageFolder(target, DebugTrace.DOCUMENT).resolve("trace.json");
            List<Map<String, Object>> steps = steps(pageJson);
            List<Map<String, Object>> documentSteps = Files.exists(documentJson) ? steps(documentJson) : List.of();
            Path caseFolder = root.resolve(segment(target.caseRef())).normalize();
            String stem = segment(target.file().replaceFirst("(?i)\\.pdf$", "")) + "-p" + page;
            Files.writeString(caseFolder.resolve(stem + ".txt"), WorkerTraceText.render(run, target.caseRef(),
                    target.file(), page, steps, documentSteps), StandardCharsets.UTF_8);
            if (!fullCase.test(target.caseRef())) return; // the lean trace wrote its picture as the image came
            Path folder = pageFolder(target, page);
            Path picture = folder.resolve("routed.png");
            if (!Files.exists(picture)) {
                try (var pngs = Files.list(folder)) {
                    picture = pngs.filter(f -> f.toString().endsWith(".png") && !f.endsWith("boxes.png")).sorted()
                            .findFirst().orElse(null);
                }
            }
            if (picture != null) writePicture(Files.readAllBytes(picture), caseFolder.resolve(stem + ".jpg"));
        } catch (IOException | RuntimeException e) {
            org.slf4j.LoggerFactory.getLogger(DebugTraceWriter.class).warn("WORKER_TRACE_NOT_WRITTEN page={} type={}",
                    page, e.getClass().getSimpleName());
        }
    }

    @SuppressWarnings("unchecked")
    private static List<Map<String, Object>> steps(Path json) throws IOException {
        Map<String, Object> trace = JSON.readValue(json.toFile(), new TypeReference<LinkedHashMap<String, Object>>() { });
        List<Map<String, Object>> out = new ArrayList<>();
        for (Object o : list(trace.get("steps"))) if (o instanceof Map<?, ?> m) out.add((Map<String, Object>) m);
        return out;
    }

    /** The folder of one page of one file of one case. */
    public Path pageFolder(DebugTrace.Target target, int page) {
        Path folder = root.resolve(segment(target.caseRef())).resolve(segment(target.file()))
                .resolve(page == DebugTrace.DOCUMENT ? "document" : "page-" + page).normalize();
        if (!folder.startsWith(root)) throw new IllegalArgumentException("trace folder outside the trace root");
        return folder;
    }

    /**
     * Task 0350: the page picture as a JPEG at most {@link #PICTURE_WIDTH} wide (digits on a fax stay readable). A
     * picture that cannot be read is left out (logged); the trace text is written either way.
     */
    static void writePicture(byte[] image, Path jpeg) throws IOException {
        BufferedImage read = ImageIO.read(new ByteArrayInputStream(image));
        if (read == null) {
            org.slf4j.LoggerFactory.getLogger(DebugTraceWriter.class).warn("WORKER_TRACE_PICTURE_NOT_READ");
            return;
        }
        int width = Math.min(PICTURE_WIDTH, read.getWidth());
        int height = Math.max(1, (int) Math.round(read.getHeight() * (width / (double) read.getWidth())));
        BufferedImage out = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = out.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
        g.setColor(Color.WHITE);
        g.fillRect(0, 0, width, height);
        g.drawImage(read, 0, 0, width, height, null);
        g.dispose();
        Files.createDirectories(jpeg.getParent());
        javax.imageio.ImageWriter writer = ImageIO.getImageWritersByFormatName("jpeg").next();
        javax.imageio.ImageWriteParam param = writer.getDefaultWriteParam();
        param.setCompressionMode(javax.imageio.ImageWriteParam.MODE_EXPLICIT);
        param.setCompressionQuality(0.85f);
        try (var stream = ImageIO.createImageOutputStream(jpeg.toFile())) {
            writer.setOutput(stream);
            writer.write(null, new javax.imageio.IIOImage(out, null, null), param);
        } finally {
            writer.dispose();
        }
    }

    private void writePage(DebugTrace.Target target, int page, List<DebugTrace.Entry> entries,
                           List<DebugTrace.Image> images, List<DebugTrace.Box> boxes) {
        try {
            Path folder = pageFolder(target, page);
            Files.createDirectories(folder);
            Path json = folder.resolve("trace.json");
            Map<String, Object> trace = Files.exists(json)
                    ? JSON.readValue(json.toFile(), new TypeReference<LinkedHashMap<String, Object>>() { })
                    : new LinkedHashMap<>();
            trace.put("case", target.caseRef());
            trace.put("file", target.file());
            trace.put("page", page);
            List<Object> steps = list(trace.get("steps"));
            for (DebugTrace.Entry e : entries) {
                Map<String, Object> step = new LinkedHashMap<>();
                step.put("at", e.at().toString());
                step.put("step", e.step());
                step.put("data", e.data());
                steps.add(step);
            }
            trace.put("steps", steps);
            List<Object> allBoxes = list(trace.get("boxes"));
            for (DebugTrace.Box b : boxes) {
                Map<String, Object> box = new LinkedHashMap<>();
                box.put("layer", b.layer());
                box.put("label", b.label());
                box.put("box", List.of(b.left(), b.top(), b.width(), b.height()));
                allBoxes.add(box);
            }
            trace.put("boxes", allBoxes);
            if (!fullCase.test(target.caseRef())) {
                // Task 0350, the lean trace: trace.json only; the page picture goes straight to the worker trace's
                // JPEG (the routed page wins; any other picture only while the page has none).
                JSON.writeValue(json.toFile(), trace);
                if (page != DebugTrace.DOCUMENT) leanPicture(target, page, images);
                return;
            }
            for (DebugTrace.Image image : images) {
                Files.write(folder.resolve(segment(image.name()) + ".png"), image.png());
            }
            JSON.writeValue(json.toFile(), trace);
            Files.writeString(folder.resolve("trace.md"), markdown(trace), StandardCharsets.UTF_8);
            drawBoxes(folder, allBoxes);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private void leanPicture(DebugTrace.Target target, int page, List<DebugTrace.Image> images) {
        Path jpeg = root.resolve(segment(target.caseRef())).normalize()
                .resolve(segment(target.file().replaceFirst("(?i)\\.pdf$", "")) + "-p" + page + ".jpg");
        DebugTrace.Image chosen = images.stream().filter(i -> i.name().equals("routed")).findFirst()
                .orElse(Files.exists(jpeg) ? null : images.stream().sorted(java.util.Comparator.comparing(
                        DebugTrace.Image::name)).findFirst().orElse(null));
        if (chosen == null) return;
        try {
            writePicture(chosen.png(), jpeg);
        } catch (IOException | RuntimeException e) {
            org.slf4j.LoggerFactory.getLogger(DebugTraceWriter.class).warn("WORKER_TRACE_PICTURE_NOT_WRITTEN page={} type={}",
                    page, e.getClass().getSimpleName());
        }
    }

    @SuppressWarnings("unchecked")
    private static List<Object> list(Object value) {
        return value instanceof List<?> l ? new ArrayList<>((List<Object>) l) : new ArrayList<>();
    }

    /** {@code boxes.png}: the page as routed (else as straightened) with every box drawn and labelled. */
    @SuppressWarnings("unchecked")
    private static void drawBoxes(Path folder, List<Object> boxes) throws IOException {
        Path base = Files.exists(folder.resolve("routed.png")) ? folder.resolve("routed.png")
                : folder.resolve("straightened.png");
        if (boxes.isEmpty() || !Files.exists(base)) return;
        BufferedImage page = ImageIO.read(new ByteArrayInputStream(Files.readAllBytes(base)));
        if (page == null) return;
        BufferedImage out = new BufferedImage(page.getWidth(), page.getHeight(), BufferedImage.TYPE_INT_RGB);
        Graphics2D g = out.createGraphics();
        try {
            g.drawImage(page, 0, 0, null);
            g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            int w = out.getWidth();
            int h = out.getHeight();
            g.setStroke(new BasicStroke(Math.max(2f, w / 600f)));
            g.setFont(new Font(Font.SANS_SERIF, Font.BOLD, Math.max(10, w / 110)));
            for (Object o : boxes) {
                Map<String, Object> box = (Map<String, Object>) o;
                List<Number> b = (List<Number>) box.get("box");
                String layer = String.valueOf(box.get("layer"));
                Color color = color(layer);
                int x = (int) Math.round(b.get(0).doubleValue() * w);
                int y = (int) Math.round(b.get(1).doubleValue() * h);
                int bw = Math.max(1, (int) Math.round(b.get(2).doubleValue() * w));
                int bh = Math.max(1, (int) Math.round(b.get(3).doubleValue() * h));
                g.setColor(color);
                g.drawRect(x, y, bw, bh);
                Object label = box.get("label");
                g.drawString(layer + (label == null ? "" : ": " + label), x, Math.max(g.getFont().getSize(), y - 3));
            }
        } finally {
            g.dispose();
        }
        ImageIO.write(out, "png", folder.resolve("boxes.png").toFile());
    }

    static Color color(String layer) {
        return switch (layer.toLowerCase(Locale.ROOT)) {
            case "found" -> new Color(0, 90, 220);
            case "covered" -> new Color(220, 0, 0);
            case "person" -> new Color(230, 130, 0);
            case "vision" -> new Color(150, 0, 200);
            case "final-check" -> new Color(0, 150, 60);
            case "dropped" -> new Color(120, 120, 120);
            default -> Color.MAGENTA;
        };
    }

    @SuppressWarnings("unchecked")
    static String markdown(Map<String, Object> trace) throws IOException {
        StringBuilder md = new StringBuilder();
        Object page = trace.get("page");
        md.append("# ").append(trace.get("case")).append(" / ").append(trace.get("file")).append(" / ")
                .append(Integer.valueOf(0).equals(page) ? "document" : "page " + page).append("\n\n");
        md.append("Development debug trace (task 0181). Test-set data only.\n\n");
        for (Object o : list(trace.get("steps"))) {
            Map<String, Object> step = (Map<String, Object>) o;
            md.append("## ").append(step.get("step")).append("  \n`").append(step.get("at")).append("`\n\n");
            Map<String, Object> data = (Map<String, Object>) step.get("data");
            if (data == null) continue;
            for (Map.Entry<String, Object> e : data.entrySet()) {
                Object v = e.getValue();
                if (v instanceof List<?> l && !l.isEmpty() && (l.get(0) instanceof Map || l.get(0) instanceof String)) {
                    md.append("- **").append(e.getKey()).append("** (").append(l.size()).append("):\n");
                    for (Object item : l) md.append("  - ").append(inline(item)).append('\n');
                } else {
                    md.append("- **").append(e.getKey()).append("**: ").append(inline(v)).append('\n');
                }
            }
            md.append('\n');
        }
        List<Object> boxes = list(trace.get("boxes"));
        if (!boxes.isEmpty()) {
            md.append("## Boxes (boxes.png)\n\n");
            for (Object o : boxes) md.append("- ").append(inline(o)).append('\n');
        }
        return md.toString();
    }

    private static String inline(Object value) throws IOException {
        if (value instanceof String s) return s;
        return LINE.writeValueAsString(value);
    }

    /** A safe folder or file name: letters, digits, dot, dash and underscore. */
    static String segment(String name) {
        String s = name == null ? "" : name.replaceAll("[^A-Za-z0-9._-]", "_");
        while (s.startsWith(".")) s = s.substring(1);
        return s.isEmpty() ? "_" : s;
    }
}
