import org.apache.pdfbox.Loader;
import org.apache.pdfbox.multipdf.PDFMergerUtility;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;

import java.io.File;
import java.io.FileWriter;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * Install-ops L1 load mix (docs/design/install-ops.md 3.2, design chat 21 Dec 08:45 (a)): one mix document, made of pool
 * documents of one made-up contract, in order, followed by generated typed filler pages.
 *
 *   java -cp <pdfbox jars> JoinMix.java <out.pdf> <filler pages> <seed> <part.pdf>...
 *
 * Every tenth filler page carries two made-up values (an SSN and a date of birth, drawn from the seed); the others are
 * ordinary text. Their answer list goes to <out.pdf>.filler.tsv: page, kind, value. Nothing is printed.
 */
public class JoinMix {
    public static void main(String[] args) throws Exception {
        if (args.length < 3) throw new IllegalArgumentException("usage: JoinMix <out.pdf> <filler pages> <seed> <part.pdf>...");
        File out = new File(args[0]);
        int filler = Integer.parseInt(args[1]);
        Random random = new Random(Long.parseLong(args[2]));
        try (PDDocument document = new PDDocument()) {
            PDFMergerUtility merger = new PDFMergerUtility();
            for (int i = 3; i < args.length; i++) {
                try (PDDocument part = Loader.loadPDF(new File(args[i]))) {
                    merger.appendDocument(document, part);
                }
            }
            int partPages = document.getNumberOfPages();
            List<String> answers = new ArrayList<>();
            PDType1Font font = new PDType1Font(Standard14Fonts.FontName.HELVETICA);
            for (int n = 1; n <= filler; n++) {
                int pageNo = partPages + n;
                List<String> lines = new ArrayList<>(List.of(
                        "Supporting page " + n + " of the file",
                        "Monthly income is reviewed every year by the lender.",
                        "The borrower agrees to the terms set out in this file.",
                        "Payments are due on the first day of each month."));
                if (n % 10 == 1) {
                    String ssn = String.format("%03d-%02d-%04d", 400 + random.nextInt(300), 10 + random.nextInt(89), 1000 + random.nextInt(9000));
                    String dob = String.format("%02d/%02d/%04d", 1 + random.nextInt(12), 1 + random.nextInt(28), 1940 + random.nextInt(60));
                    lines.add("Borrower SSN: " + ssn);
                    lines.add("Date of Birth: " + dob);
                    answers.add(pageNo + "\tSSN\t" + ssn);
                    answers.add(pageNo + "\tDate of birth\t" + dob);
                }
                PDPage page = new PDPage(PDRectangle.LETTER);
                document.addPage(page);
                try (PDPageContentStream content = new PDPageContentStream(document, page)) {
                    content.beginText();
                    content.setFont(font, 12);
                    content.setLeading(24);
                    content.newLineAtOffset(72, 700);
                    for (String line : lines) {
                        content.showText(line);
                        content.newLine();
                    }
                    content.endText();
                }
            }
            document.save(out);
            try (FileWriter w = new FileWriter(out.getPath() + ".filler.tsv")) {
                for (String a : answers) w.write(a + "\n");
            }
        }
    }
}
