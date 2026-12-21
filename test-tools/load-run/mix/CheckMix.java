import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.rendering.ImageType;
import org.apache.pdfbox.rendering.PDFRenderer;
import org.apache.pdfbox.text.PDFTextStripper;

import javax.imageio.ImageIO;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

/**
 * Install-ops L1 (docs/design/install-ops.md 3.4, "nothing leaked"): reads each delivered file as a reader would, its text
 * layer and Tesseract OCR of every page at 220 dpi, and looks for the values of its own answer list. Prints kinds and
 * counts only, never a value. The matching is CheckDelivered's (owner-files): a run of words that makes up the value, or
 * one word that holds it, compared on letters and digits only.
 *
 * Its original is read the same way first. Only a value this reading finds in the original can be proved absent from the
 * delivered file (a photo copy's values, for one, OCR may not read at all); the others are counted as not provable here
 * and are left to the by-eye sample.
 *
 *   java -cp <pdfbox jars> CheckMix.java <jobs.tsv> <threads>
 *
 * jobs.tsv: one line per delivered file, "<label>\t<delivered.pdf>\t<original.pdf>\t<values file>"; a values file has
 * "kind\tvalue" lines. Exit 0 when no file holds a value.
 */
public class CheckMix {
    public static void main(String[] args) throws Exception {
        List<String[]> jobs = new ArrayList<>();
        for (String line : Files.readAllLines(Path.of(args[0]))) if (!line.isBlank()) jobs.add(line.split("\t"));
        ExecutorService pool = Executors.newFixedThreadPool(Integer.parseInt(args[1]));
        List<Future<String>> results = new ArrayList<>();
        for (String[] job : jobs) results.add(pool.submit(() -> check(job[0], job[1], job[2], job[3])));
        int leaks = 0;
        int values = 0;
        int provable = 0;
        Map<String, Integer> byKind = new TreeMap<>();
        for (Future<String> f : results) {
            String r = f.get();
            System.out.println(r);
            String[] counts = r.substring(r.indexOf("provable ") + 9).split(" of ")[0].split("/");
            provable += Integer.parseInt(counts[0]);
            values += Integer.parseInt(counts[1]);
            if (r.startsWith("LEAK")) {
                leaks++;
                for (String part : r.substring(r.indexOf('[') + 1, r.lastIndexOf(']')).split("; ")) {
                    String kind = part.substring(0, part.lastIndexOf(' '));
                    byKind.merge(kind, Integer.parseInt(part.substring(part.lastIndexOf(' ') + 1)), Integer::sum);
                }
            }
        }
        pool.shutdown();
        System.out.println("values provable in the originals: " + provable + " of " + values);
        System.out.println(leaks == 0 ? "ALL CLEAN " + jobs.size() + " files" : leaks + " of " + jobs.size() + " files WITH A VALUE " + byKind);
        System.exit(leaks == 0 ? 0 : 1);
    }

    static String check(String label, String delivered, String original, String valuesFile) throws Exception {
        List<String> after = read(delivered);
        List<String> before = read(original);
        Map<String, Integer> found = new TreeMap<>();
        int values = 0;
        int provable = 0;
        for (String line : Files.readAllLines(Path.of(valuesFile))) {
            if (line.isBlank()) continue;
            String[] kv = line.split("\t", 2);
            String value = kv[1].replaceAll("[^0-9A-Za-z]", "").toLowerCase();
            values++;
            if (value.length() < 4 || !appears(value, before)) continue;
            provable++;
            if (appears(value, after)) found.merge(kv[0], 1, Integer::sum);
        }
        String counts = " provable " + provable + "/" + values + " of its values";
        if (found.isEmpty()) return "CLEAN " + label + counts;
        List<String> parts = new ArrayList<>();
        found.forEach((k, n) -> parts.add(k + " " + n));
        return "LEAK  " + label + " [" + String.join("; ", parts) + "]" + counts;
    }

    static List<String> read(String file) throws Exception {
        try (PDDocument doc = Loader.loadPDF(new File(file))) {
            return words(new PDFTextStripper().getText(doc) + "\n" + ocr(doc));
        }
    }

    static List<String> words(String text) {
        List<String> words = new ArrayList<>();
        for (String w : text.split("\\s+")) {
            String c = w.replaceAll("[^0-9A-Za-z]", "").toLowerCase();
            if (!c.isEmpty()) words.add(c);
        }
        return words;
    }

    /** A run of words that makes up the value, or one word that holds it (as the product's own final check). */
    static boolean appears(String value, List<String> words) {
        for (int i = 0; i < words.size(); i++) {
            if (words.get(i).contains(value)) return true;
            StringBuilder run = new StringBuilder();
            for (int j = i; j < words.size() && run.length() < value.length(); j++) {
                run.append(words.get(j));
                if (run.toString().equals(value)) return true;
            }
        }
        return false;
    }

    static String ocr(PDDocument doc) throws Exception {
        PDFRenderer renderer = new PDFRenderer(doc);
        StringBuilder all = new StringBuilder();
        Path dir = Files.createTempDirectory("lv-mix-check");
        try {
            for (int i = 0; i < doc.getNumberOfPages(); i++) {
                Path png = dir.resolve("p" + i + ".png");
                ImageIO.write(renderer.renderImageWithDPI(i, 220, ImageType.RGB), "png", png.toFile());
                Process p = new ProcessBuilder("tesseract", png.toString(), "stdout", "--psm", "3")
                        .redirectError(ProcessBuilder.Redirect.DISCARD).start();
                all.append(new String(p.getInputStream().readAllBytes(), StandardCharsets.UTF_8)).append('\n');
                p.waitFor();
                Files.deleteIfExists(png);
            }
        } finally {
            Files.deleteIfExists(dir);
        }
        return all.toString();
    }
}
