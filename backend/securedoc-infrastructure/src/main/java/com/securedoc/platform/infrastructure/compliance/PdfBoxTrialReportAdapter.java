package com.securedoc.platform.infrastructure.compliance;

import com.securedoc.platform.application.compliance.SensitiveTypeNames;
import com.securedoc.platform.application.port.out.TrialReportPdfPort;
import com.securedoc.platform.application.review.ReviewReasonWords;
import com.securedoc.platform.application.trial.TrialReportContent;
import com.securedoc.platform.application.trial.TrialReportContent.Bucket;
import com.securedoc.platform.domain.error.LvErrorCode;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDDocumentInformation;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.PDType0Font;
import org.springframework.stereotype.Component;

import java.awt.Color;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.time.Instant;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Task 0303 (R7): the trial report as a PDF. US Letter, the compliance report's embedded IBM Plex fonts, built in
 * memory and never stored. Page 1 is the summary a business reader needs; the detail follows. Cases and documents are
 * named by number only; every page says it holds no values, file names or names read from the documents.
 */
@Component
public class PdfBoxTrialReportAdapter implements TrialReportPdfPort {

    static final String NO_VALUES = "Contains no values, file names or names read from your documents.";
    private static final float W = PDRectangle.LETTER.getWidth();
    private static final float H = PDRectangle.LETTER.getHeight();
    private static final float SIDE = 54f;
    private static final float TOP = 54f;
    private static final float FOOTER_Y = 36f;
    private static final float CONTENT_W = W - 2 * SIDE;
    private static final Color INK = new Color(0x15, 0x17, 0x1a);
    private static final Color MUTED = new Color(0x62, 0x68, 0x72);
    private static final Color RULE = new Color(0xe1, 0xe3, 0xe6);
    private static final DateTimeFormatter DAY_TIME = DateTimeFormatter.ofPattern("d MMM yyyy, HH:mm", Locale.US);
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm", Locale.US);

    @Override
    public byte[] render(TrialReportContent content) {
        try (PDDocument doc = new PDDocument(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            PDDocumentInformation info = new PDDocumentInformation();
            info.setTitle("Trial report");
            info.setCreator("LexaVault");
            doc.setDocumentInformation(info);
            Writer w = new Writer(doc, new PdfBoxComplianceReportAdapter.Fonts(doc), content);
            w.write();
            doc.save(out);
            return out.toByteArray();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    static String n(long value) {
        return String.format(Locale.US, "%,d", value);
    }

    static String share(int part, int whole) {
        if (whole == 0) return "0 %";
        return String.format(Locale.US, "%.1f %%", 100.0 * part / whole);
    }

    static String oneDecimal(double value) {
        return String.format(Locale.US, "%,.1f", value);
    }

    static String plural(long count, String one, String many) {
        return n(count) + " " + (count == 1 ? one : many);
    }

    static String minutes(double m) {
        if (m < 1) return "under a minute";
        if (m < 90) return Math.round(m) + " minutes";
        return String.format(Locale.US, "%.1f hours", m / 60.0);
    }

    /** "Social Security Numbers 212, dates of birth 188": a kind's name for a count line. */
    static String kind(String key) {
        return SensitiveTypeNames.name(key);
    }

    /** An LV code's title and what to do, from the product's own catalogue; a code it does not know as it is. */
    static String stopWords(String code) {
        return LvErrorCode.fromCode(code)
                .map(c -> c.title() + (c.whatToDo().isBlank() ? "" : ". What to do: " + c.whatToDo()))
                .orElse("No description recorded for this code.");
    }

    static final class Writer {
        private final PDDocument doc;
        private final PdfBoxComplianceReportAdapter.Fonts f;
        private final TrialReportContent c;
        private final List<PDPage> pages = new ArrayList<>();
        private PDPageContentStream cs;
        private float y;

        Writer(PDDocument doc, PdfBoxComplianceReportAdapter.Fonts fonts, TrialReportContent content) {
            this.doc = doc;
            this.f = fonts;
            this.c = content;
        }

        void write() throws IOException {
            newPage();
            summary();
            kinds();
            pagesForAPerson();
            stoppedAndRefused();
            checks();
            items();
            notMeasured();
            close();
            decorate();
        }

        private String when(Instant at) {
            return at == null ? "not recorded" : DAY_TIME.format(at.atZone(c.zone()));
        }

        // ---- page 1 ---------------------------------------------------------------------------------------------

        private void summary() throws IOException {
            TrialReportContent.Totals t = c.totals();
            line(f.semibold, 18f, INK, "Trial report");
            line(f.sans, 9f, MUTED, c.entityName() + " · " + when(c.from()) + " to "
                    + TIME.format(c.to().atZone(c.zone())) + " (" + c.zone().getId() + ")"
                    + " · made " + when(c.createdAt()));
            y -= 6f;
            wrap(f.semibold, 12f, INK, "Your trial: " + plural(t.documentsIn(), "document", "documents") + " ("
                    + plural(t.pagesIn(), "page", "pages") + ") in " + plural(t.cases(), "case", "cases") + ".");
            y -= 4f;

            List<String> found = new ArrayList<>();
            for (TrialReportContent.KindLine k : c.kinds()) {
                int covered = k.coveredAutomatically() + k.coveredByAPerson();
                if (covered > 0) found.add(kind(k.kind()) + " " + n(covered));
            }
            bullet("Found and covered: " + plural(t.itemsCovered(), "item", "items") + ".",
                    found.isEmpty() ? "Nothing was covered." : String.join(", ", found) + ". Never a value.");

            TrialReportContent.Checks ch = c.checks();
            if (ch.deliveredDocuments() == 0) {
                bullet("Nothing was delivered yet, so no delivered file has been checked.", null);
            } else if (ch.notVerified() == 0 && ch.verificationFailed() == 0) {
                bullet("Nothing readable was left behind.", "Every delivered file was read again after covering, and "
                        + "each covered item was checked to be gone (" + n(ch.verified()) + " files, 0 failed). "
                        + "A separate check looked over every page for anything missed (" + n(ch.finalChecked())
                        + " files). A file that fails a check is never delivered.");
            } else {
                bullet("Check the delivered files below.", n(ch.notVerified()) + " of " + n(ch.deliveredDocuments())
                        + " delivered files have no record of being read again after covering.");
            }

            bullet("Delivered without a person: " + n(t.deliveredWithoutAPerson()) + " of " + n(t.cases()) + " cases.",
                    "Delivered in all: " + plural(t.cases(Bucket.DELIVERED), "case", "cases") + " ("
                            + plural(t.documents(Bucket.DELIVERED), "document", "documents") + ").");

            TrialReportContent.Pages p = c.pages();
            Double per1000 = p.systemReviewsPer1000(t.cases());
            bullet("System reviews: " + n(p.casesSystemReview()) + " of " + n(t.cases()) + " cases"
                            + (per1000 == null ? "" : ", " + oneDecimal(per1000) + " per 1,000") + " (target 0).",
                    "A system review is a case sent to a person although its pages can be read: LexaVault could not "
                            + "decide alone. True reviews, where every page waiting is one no one can read: "
                            + n(p.casesTrueReview()) + ". Both by LexaVault's own reasons; whether a person agrees "
                            + "no machine could read a page is not measured here.");
            bullet("Pages that need a person: " + n(p.needingAPerson()) + " of " + n(t.pagesIn()) + " ("
                    + share(p.needingAPerson(), t.pagesIn()) + "), in " + plural(t.cases(Bucket.IN_REVIEW), "case", "cases")
                    + " waiting in Review.", null);
            sub(n(p.unreadable()) + " " + (p.unreadable() == 1 ? "page" : "pages")
                    + " no one can read (a smudge, a faded copy): these would need a person anyway.");
            String top = p.reasons().stream().filter(r -> !com.securedoc.platform.application.review.ReviewReasons
                            .unreadable(r.code())).limit(2)
                    .map(r -> "\"" + ReviewReasonWords.words(r.code()) + "\" (" + r.pages() + ")")
                    .reduce((a, b) -> a + " and " + b).orElse(null);
            sub(n(p.notDecidedAlone()) + " " + (p.notDecidedAlone() == 1 ? "page" : "pages")
                    + " LexaVault could not decide alone." + (top == null ? "" : " For example " + top + "."));
            if (p.casesHeldByFieldCheckOnly() > 0) {
                sub(plural(p.casesHeldByFieldCheckOnly(), "case waits", "cases wait")
                        + " for a check of the case's fields, with no page to look at.");
            }

            int unaccounted = t.documents(Bucket.UNACCOUNTED);
            bullet("Stopped: " + n(t.documents(Bucket.STOPPED)) + ". Refused at intake: " + n(t.refusedDrops())
                    + (t.refusedDrops() == 1 ? " drop" : " drops") + ". Unaccounted: " + n(unaccounted) + ".",
                    (t.documents(Bucket.WORKING) > 0 ? n(t.documents(Bucket.WORKING)) + " documents are still working. " : "")
                            + (t.documents(Bucket.CLOSED) > 0 ? n(t.documents(Bucket.CLOSED)) + " documents were closed by a person. " : "")
                            + (t.doubles().isEmpty() ? "Nothing was taken in or done twice."
                            : "Taken in or done twice: " + String.join("; ", t.doubles()) + "."));

            TrialReportContent.Speed s = c.speed();
            if (s.minutesPer100Documents() == null) {
                bullet("Speed: not measured (nothing was delivered yet).", null);
            } else {
                bullet("Speed: 100 documents in " + minutes(s.minutesPer100Documents()) + " on this server"
                        + (c.hardware() == null ? "" : " (" + c.hardware() + ")") + ".",
                        "From the first case in (" + when(s.firstIn()) + ") to the last delivery (" + when(s.lastOut())
                                + ")" + (s.minutesPer100Pages() == null ? "" : "; 100 pages in "
                                + minutes(s.minutesPer100Pages())) + ".");
            }
            TrialReportContent.Estimate e = s.atVolume();
            if (e != null) {
                bullet("At your volume (you said " + n(e.monthlyDocuments()) + " documents a month): about "
                                + n(Math.round(e.machineHours())) + " hours of machine time and about "
                                + n(e.pagesForAPerson()) + " pages for a person a month (about " + n(e.unreadablePages())
                                + " of them unreadable).",
                        "An estimate from this trial's own rate and mix of documents; your documents may differ.");
            }
        }

        private void bullet(String head, String detail) throws IOException {
            y -= 3f;
            List<String> lines = split(f.medium, 10f, head, CONTENT_W - 14f);
            for (int i = 0; i < lines.size(); i++) {
                ensure(15f);
                if (i == 0) text(cs, f.medium, 10f, INK, SIDE, y, "•");
                text(cs, f.medium, 10f, INK, SIDE + 14f, y, lines.get(i));
                y -= 14f;
            }
            if (detail != null) {
                for (String l : split(f.sans, 9f, detail, CONTENT_W - 14f)) {
                    ensure(13f);
                    text(cs, f.sans, 9f, MUTED, SIDE + 14f, y, l);
                    y -= 12.5f;
                }
            }
        }

        private void sub(String textLine) throws IOException {
            List<String> lines = split(f.sans, 9.5f, textLine, CONTENT_W - 40f);
            for (int i = 0; i < lines.size(); i++) {
                ensure(13f);
                if (i == 0) text(cs, f.sans, 9.5f, INK, SIDE + 24f, y, f.safe(f.sans, "–"));
                text(cs, f.sans, 9.5f, INK, SIDE + 34f, y, lines.get(i));
                y -= 13f;
            }
        }

        // ---- the detail -----------------------------------------------------------------------------------------

        private void kinds() throws IOException {
            newPage();
            heading("What was found, by kind");
            if (c.kinds().isEmpty()) {
                line(f.sans, 9.5f, INK, "Nothing was found.");
                return;
            }
            float[] cols = {150f, 52f, 64f, 62f, 58f, 58f, 60f};
            row(cols, true, "Kind", "Found", "Covered automatically", "Covered after a person's look",
                    "Kept visible by a person", "Left by a rule", "Waiting for a person");
            for (TrialReportContent.KindLine k : c.kinds()) {
                row(cols, false, kind(k.kind()), n(k.found()), n(k.coveredAutomatically()), n(k.coveredByAPerson()),
                        n(k.keptByAPerson()), n(k.notCoveredAutomatically()), n(k.waiting()));
            }
            y -= 4f;
            wrap(f.sans, 8.5f, MUTED, "Left by a rule: found, and left visible by the entity's own settings (a kind it "
                    + "does not redact, or a value a rule keeps). Pages to check are counted below, not here.");
        }

        private void pagesForAPerson() throws IOException {
            TrialReportContent.Pages p = c.pages();
            heading("Pages that need a person, and why");
            if (p.lines().isEmpty()) {
                line(f.sans, 9.5f, INK, "None.");
                return;
            }
            wrap(f.sans, 9f, MUTED, "A page counts once under each reason it carries. \"Cannot be read\" pages would "
                    + "need a person anyway; the rest are pages LexaVault could not decide alone.");
            y -= 2f;
            float[] cols = {CONTENT_W - 60f, 60f};
            row(cols, true, "Reason", "Pages");
            for (TrialReportContent.ReasonCount r : p.reasons()) {
                row(cols, false, ReviewReasonWords.words(r.code()), n(r.pages()));
            }
            y -= 6f;
            sub2("Every page");
            for (TrialReportContent.PageLine l : p.lines()) {
                List<String> words = new ArrayList<>();
                for (String r : l.reasons()) words.add(ReviewReasonWords.words(r));
                wrap(f.sans, 9f, INK, "Case " + l.caseNumber() + " · document " + l.documentNumber() + " · page "
                        + l.page() + (l.unreadable() ? " · cannot be read" : "") + ": " + String.join("; ", words));
            }
        }

        private void stoppedAndRefused() throws IOException {
            heading("Stopped and refused");
            if (c.stopped().isEmpty() && c.refused().isEmpty()) {
                line(f.sans, 9.5f, INK, "Nothing was stopped or refused.");
                return;
            }
            for (TrialReportContent.CodeLine l : c.stopped()) {
                wrap(f.medium, 9.5f, INK, "Stopped, " + l.code() + ": " + plural(l.cases(), "case", "cases") + " ("
                        + plural(l.documents(), "document", "documents") + ")");
                wrap(f.sans, 9f, MUTED, "    " + stopWords(l.code()));
            }
            for (TrialReportContent.CodeLine l : c.refused()) {
                wrap(f.medium, 9.5f, INK, "Refused at intake, " + SensitiveTypeNames.sentenceCase(l.code()) + ": "
                        + plural(l.cases(), "drop", "drops"));
            }
        }

        private void checks() throws IOException {
            TrialReportContent.Checks ch = c.checks();
            heading("How we know nothing readable was left");
            float[] cols = {CONTENT_W - 80f, 80f};
            row(cols, true, "Delivered files", "Files");
            row(cols, false, "Delivered", n(ch.deliveredDocuments()));
            row(cols, false, "Read again after covering, every covered item gone", n(ch.verified()));
            row(cols, false, "Failed that check on an earlier try (fixed before delivery)", n(ch.verificationFailed()));
            row(cols, false, "Looked over by the final check", n(ch.finalChecked()));
            row(cols, false, "Looked over by the second check (when switched on)", n(ch.secondChecked()));
            row(cols, false, "No record of the check after covering", n(ch.notVerified()));
            y -= 4f;
            wrap(f.sans, 9f, INK, "Pages the final and second checks sent to a person over the whole trial: "
                    + n(ch.pagesSentToAPerson()) + " (counted in the pages above).");
            y -= 4f;
            wrap(f.sans, 9f, MUTED, "How the checks work. After covering, LexaVault reads each finished file again and "
                    + "checks that every covered item is gone, from the picture and from the text. The final check then "
                    + "looks over every page for anything of a sensitive kind still readable; what it finds goes to a "
                    + "person, never out. Where the entity switches it on, a second, separate check reads the finished "
                    + "file too. A file that fails a check is never delivered.");
        }

        private void items() throws IOException {
            heading("Every item in the delivered documents");
            if (c.delivered().isEmpty()) {
                line(f.sans, 9.5f, INK, "No document was delivered.");
                return;
            }
            for (TrialReportContent.DocumentItems d : c.delivered()) {
                ensure(30f);
                y -= 2f;
                line(f.medium, 9.5f, INK, "Case " + d.caseNumber() + " · document " + d.documentNumber());
                if (d.items().isEmpty()) wrap(f.sans, 9f, MUTED, "    Nothing found to hide.");
                for (TrialReportContent.Item it : d.items()) {
                    wrap(f.sans, 8.8f, INK, "    Page " + it.page() + " · " + kind(it.kind()) + " · " + outcome(it.outcome())
                            + " · found by " + foundBy(it.foundBy()) + " · " + decided(it));
                }
            }
        }

        private void notMeasured() throws IOException {
            heading("What was not measured");
            wrap(f.sans, 9f, INK, "• Document types: the report counts by kind of item only; it does not yet tell a "
                    + "pay slip from a bank statement.");
            wrap(f.sans, 9f, INK, "• The time a person needs per page in Review.");
            wrap(f.sans, 9f, INK, "• Refused drops: they made no case, so their documents and pages are not counted.");
            wrap(f.sans, 9f, INK, "• Items on pages still waiting for a person: they are counted when a person decides.");
            if (c.hardware() == null) wrap(f.sans, 9f, INK, "• The server's hardware: not given for this report.");
        }

        private static String outcome(String code) {
            return switch (code) {
                case "HIDDEN" -> "hidden";
                case "NOT_HIDDEN" -> "not hidden";
                default -> "waiting";
            };
        }

        private static String foundBy(String paths) {
            if (paths == null || paths.isBlank()) return "not recorded";
            List<String> parts = new ArrayList<>();
            for (String p : paths.split("[+,]")) parts.add(PdfBoxRedactionRecordAdapter.words(p.strip()));
            return String.join(" and ", parts);
        }

        private static String decided(TrialReportContent.Item it) {
            if (it.decidedBy() == null) return "who decided: not recorded";
            if (it.decidedBy().equals("AUTOMATIC")) return "decided automatically";
            return "decided by a person" + (it.heldReason() == null || it.heldReason().isBlank() ? ""
                    : " (held because: " + PdfBoxRedactionRecordAdapter.words(it.heldReason()) + ")");
        }

        // ---- drawing --------------------------------------------------------------------------------------------

        private void heading(String textLine) throws IOException {
            ensure(44f);
            y -= 14f;
            line(f.semibold, 12f, INK, textLine);
            cs.setStrokingColor(RULE);
            cs.moveTo(SIDE, y + 4f);
            cs.lineTo(W - SIDE, y + 4f);
            cs.stroke();
            y -= 4f;
        }

        private void sub2(String textLine) throws IOException {
            ensure(24f);
            line(f.medium, 10f, INK, textLine);
        }

        private void row(float[] cols, boolean head, String... cells) throws IOException {
            PDType0Font font = head ? f.medium : f.sans;
            float size = head ? 8f : 9f;
            List<List<String>> wrapped = new ArrayList<>();
            int lines = 1;
            for (int i = 0; i < cells.length; i++) {
                List<String> l = split(font, size, cells[i], cols[i] - 6f);
                wrapped.add(l);
                lines = Math.max(lines, l.size());
            }
            float height = lines * (size + 3f) + 4f;
            ensure(height);
            float x = SIDE;
            for (int i = 0; i < cells.length; i++) {
                float yy = y;
                for (String l : wrapped.get(i)) {
                    float tx = i == 0 ? x : x + cols[i] - 6f - f.width(font, size, l);
                    text(cs, font, size, head ? MUTED : INK, tx, yy, l);
                    yy -= size + 3f;
                }
                x += cols[i];
            }
            y -= height;
            cs.setStrokingColor(RULE);
            cs.moveTo(SIDE, y + size);
            cs.lineTo(W - SIDE, y + size);
            cs.stroke();
        }

        private void line(PDType0Font font, float size, Color color, String textLine) throws IOException {
            ensure(size + 5f);
            text(cs, font, size, color, SIDE, y, f.safe(font, textLine));
            y -= size + 5f;
        }

        private void wrap(PDType0Font font, float size, Color color, String textLine) throws IOException {
            for (String l : split(font, size, textLine, CONTENT_W)) {
                ensure(size + 4f);
                text(cs, font, size, color, SIDE, y, l);
                y -= size + 4f;
            }
        }

        private List<String> split(PDType0Font font, float size, String textLine, float width) {
            String safe = f.safe(font, textLine);
            List<String> out = new ArrayList<>();
            StringBuilder cur = new StringBuilder();
            for (String word : safe.split(" ", -1)) {
                String next = cur.isEmpty() ? word : cur + " " + word;
                if (f.width(font, size, next) > width && !cur.isEmpty()) {
                    out.add(cur.toString());
                    cur = new StringBuilder(word);
                } else {
                    cur = new StringBuilder(next);
                }
            }
            if (!cur.isEmpty()) out.add(cur.toString());
            if (out.isEmpty()) out.add("");
            return out;
        }

        private void newPage() throws IOException {
            close();
            PDPage page = new PDPage(PDRectangle.LETTER);
            doc.addPage(page);
            pages.add(page);
            cs = new PDPageContentStream(doc, page);
            y = H - TOP;
        }

        private void close() throws IOException {
            if (cs != null) {
                cs.close();
                cs = null;
            }
        }

        private void ensure(float height) throws IOException {
            if (y - height < FOOTER_Y + 24f) newPage();
        }

        private void decorate() throws IOException {
            int total = pages.size();
            for (int i = 0; i < total; i++) {
                try (PDPageContentStream s = new PDPageContentStream(doc, pages.get(i),
                        PDPageContentStream.AppendMode.APPEND, true, true)) {
                    String left = f.safe(f.sans, "Trial report · " + c.entityName());
                    String right = "Page " + (i + 1) + " of " + total;
                    text(s, f.sans, 7.5f, MUTED, SIDE, FOOTER_Y + 10f, left);
                    text(s, f.sans, 7.5f, MUTED, SIDE, FOOTER_Y, "Created by LexaVault · " + NO_VALUES);
                    text(s, f.sans, 7.5f, MUTED, W - SIDE - f.width(f.sans, 7.5f, right), FOOTER_Y, right);
                }
            }
        }

        private static void text(PDPageContentStream s, PDType0Font font, float size, Color color, float x, float y,
                                 String safeText) throws IOException {
            s.beginText();
            s.setFont(font, size);
            s.setNonStrokingColor(color);
            s.newLineAtOffset(x, y);
            s.showText(safeText);
            s.endText();
        }
    }
}
