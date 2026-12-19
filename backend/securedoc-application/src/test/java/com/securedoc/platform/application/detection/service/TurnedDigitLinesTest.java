package com.securedoc.platform.application.detection.service;

import com.securedoc.platform.application.port.out.TextExtractionPort.ExtractionSource;
import com.securedoc.platform.application.port.out.TextExtractionPort.PageText;
import com.securedoc.platform.application.port.out.TextExtractionPort.TextSpan;
import com.securedoc.platform.domain.finding.FindingLocation;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * A line printed sideways in a margin is read less surely than the body: one damaged digit group hides a card number
 * from every finder. A turned line holding many digits that no found value takes is answered, so it never leaves the
 * page unseen. Made-up pages: the reader's words as it gives them, turned words with boxes taller than wide.
 */
class TurnedDigitLinesTest {

    /** A US letter page: body lines across, and the given turned words down the left margin, bottom to top. */
    private static final class Page {
        final StringBuilder text = new StringBuilder();
        final List<TextSpan> spans = new ArrayList<>();

        Page body(String line, double top) {
            double left = 0.1;
            for (String word : line.split(" ")) {
                add(word, left, top, 0.012 * word.length(), 0.014);
                left += 0.012 * word.length() + 0.01;
            }
            text.append('\n');
            return this;
        }

        /** Words of a line turned a quarter: each box narrow and tall, stacked up the margin from the bottom. */
        Page turned(String line, double left) {
            double bottom = 0.72;
            for (String word : line.split(" ")) {
                double tall = 0.0055 * word.length() * 612 / 792;
                add(word, left, bottom - tall, 0.009, tall);
                bottom -= tall + 0.006;
            }
            text.append('\n');
            return this;
        }

        private void add(String word, double left, double top, double width, double height) {
            if (!text.isEmpty() && text.charAt(text.length() - 1) != '\n') text.append(' ');
            int start = text.length();
            text.append(word);
            spans.add(new TextSpan(start, text.length(), left, top, width, height, 0.95));
        }

        PageText page() {
            return new PageText(1, 612, 792, text.toString(), spans, List.of(), ExtractionSource.OCR, 0.95);
        }

        int at(String word) {
            return text.indexOf(word);
        }
    }

    private static Page form() {
        return new Page().body("Escrow of Deposits", 0.1).body("Deposit paid by card on the date below", 0.2);
    }

    @Test
    void aTurnedCardWithOneDamagedGroupIsAnswered() {
        PageText page = form().turned("Dep. card 4111 1111 1111 1a- auth 482913", 0.04).page();

        List<TurnedDigitLines.Line> lines = TurnedDigitLines.unaccounted(page, List.of());

        assertEquals(1, lines.size());
        TurnedDigitLines.Line line = lines.get(0);
        assertEquals(19, line.digits());
        assertTrue(line.left() < 0.05 && line.height() > line.width(), "the box is the turned line, down the margin");
    }

    @Test
    void aTurnedLineWhoseCardIsFoundIsNotAnsweredForItsShortCode() {
        Page form = form().turned("Dep. card 4111 1111 1111 1111 auth 482913", 0.04);
        PageText page = form.page();
        int start = form.at("4111"), end = form.at("auth") - 1;

        List<TurnedDigitLines.Line> lines = TurnedDigitLines.unaccounted(page,
                List.of(FindingLocation.textOnly(1, start, end)));

        assertTrue(lines.isEmpty(), "the card is found; six digits of an approval code are left");
    }

    @Test
    void aTurnedLineWithFewDigitsIsNotAnswered() {
        PageText page = form().turned("Form NV-2 rev 2024 page 1 of 3", 0.04).page();
        assertTrue(TurnedDigitLines.unaccounted(page, List.of()).isEmpty(), "a turned form number");
    }

    @Test
    void manyDigitsAcrossUprightLinesAreNotATurnedLine() {
        PageText page = new Page().body("Account 4111 1111 1111 1111 paid 482913", 0.1).page();
        assertTrue(TurnedDigitLines.unaccounted(page, List.of()).isEmpty(), "upright text is the finders' own");
    }

    @Test
    void aFoundValuesBoxOverTheTurnedWordsTakesThem() {
        Page form = form().turned("Dep. card 4111 1111 1111 1a- auth 482913", 0.04);
        FindingLocation box = FindingLocation.withBounds(1, 0, 0,
                FindingLocation.BoundingBox.of(0.035, 0.3, 0.02, 0.45));
        assertTrue(TurnedDigitLines.unaccounted(form.page(), List.of(box)).isEmpty(), "a cover over the whole line");
    }
}
