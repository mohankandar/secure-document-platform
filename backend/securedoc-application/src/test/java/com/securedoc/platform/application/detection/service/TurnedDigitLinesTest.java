package com.securedoc.platform.application.detection.service;

import com.securedoc.platform.application.port.out.TextExtractionPort.ExtractionSource;
import com.securedoc.platform.application.port.out.TextExtractionPort.PageText;
import com.securedoc.platform.application.port.out.TextExtractionPort.TextSpan;
import com.securedoc.platform.application.settings.DetectionSettings;
import com.securedoc.platform.domain.document.Document;
import com.securedoc.platform.domain.document.DocumentType;
import com.securedoc.platform.domain.finding.DetectionPath;
import com.securedoc.platform.domain.finding.DetectorSource;
import com.securedoc.platform.domain.finding.EntityType;
import com.securedoc.platform.domain.finding.Finding;
import com.securedoc.platform.domain.finding.FindingLocation;
import com.securedoc.platform.domain.finding.FindingOrigin;
import com.securedoc.platform.domain.finding.FindingPlacement;
import com.securedoc.platform.domain.identity.PackageId;
import com.securedoc.platform.domain.identity.TenantId;
import com.securedoc.platform.domain.vo.Checksum;
import com.securedoc.platform.domain.vo.Confidence;
import com.securedoc.platform.domain.vo.FileName;
import com.securedoc.platform.domain.vo.MimeType;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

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
        double lineTop;

        Page turned(String line, double left) {
            return turned(line, left, 0.72);
        }

        Page turned(String line, double left, double bottom) {
            for (String word : line.split(" ")) {
                double tall = 0.0055 * word.length() * 612 / 792;
                add(word, left, bottom - tall, 0.009, tall);
                lineTop = bottom - tall;
                bottom -= tall + 0.006;
            }
            text.append('\n');
            return this;
        }

        /** One upright word at a set place and size (a group read flat, or a table cell). */
        Page upright(String word, double left, double top, double width) {
            add(word, left, top, width, 0.005);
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

    @Test
    void twoShortTurnedCodesFarApartInOneMarginAreNotAddedUp() {
        PageText page = form().turned("Ref 48291736", 0.04, 0.95).turned("Lot 55102938", 0.04, 0.30).page();
        assertTrue(TurnedDigitLines.unaccounted(page, List.of()).isEmpty(), "two lines of 8 digits, not one of 16");
    }

    @Test
    void anUprightColumnOfNumbersBesideASidewaysHeaderIsNotCounted() {
        Page form = form().turned("Account numbers listed below", 0.3, 0.5);
        for (double top : new double[]{0.38, 0.42, 0.46}) form.upright("48291736", 0.257, top, 0.096);
        assertTrue(TurnedDigitLines.unaccounted(form.page(), List.of()).isEmpty(), "the table is upright text");
    }

    @Test
    void aFoundDateTouchingADamagedGroupTakesOnlyItsOwnDigits() {
        Page form = form().turned("Dep. card 4111 1111 111-1/09/27 auth 48", 0.04);
        int date = form.at("1/09/27");

        List<TurnedDigitLines.Line> lines = TurnedDigitLines.unaccounted(form.page(),
                List.of(FindingLocation.textOnly(1, date, date + "1/09/27".length())));

        assertEquals(1, lines.size(), "the date takes its own digits, not the card group it touches");
        assertEquals(13, lines.get(0).digits(), "taking the whole word would leave 10");
    }

    @Test
    void anUprightPieceJustPastTheLineEndCounts() {
        Page form = form().turned("Dep. card 4111 1111 1111", 0.04);
        form.upright("11", 0.04, form.lineTop - 0.012, 0.009);

        List<TurnedDigitLines.Line> lines = TurnedDigitLines.unaccounted(form.page(), List.of());

        assertEquals(1, lines.size());
        assertEquals(14, lines.get(0).digits(), "the last group's end read flat");
    }

    private static final Set<EntityType> ALL_ON = java.util.EnumSet.allOf(EntityType.class);

    @Test
    void aTurnedSsnOfNineDigitsInOneGroupIsAnswered() {
        PageText page = form().turned("Buyer SSN 123-45-6789", 0.04).page();
        List<TurnedDigitLines.Line> lines = TurnedDigitLines.unaccounted(page, List.of());
        assertEquals(1, lines.size(), "nine digits in one group, under the twelve a card needs");
        assertEquals(9, lines.get(0).group());
    }

    @Test
    void aDateIsNoGroupOfNine() {
        PageText page = form().turned("Printed 01/02/2019 page 2", 0.04).page();
        assertTrue(TurnedDigitLines.unaccounted(page, List.of(), ALL_ON).isEmpty(), "a group of 8, 9 digits in all");
    }

    @Test
    void aDamagedSsnBesideItsLabelIsAnsweredWhenTheKindIsOn() {
        PageText page = form().turned("Social Security Number 123-4S-6789", 0.04).page();
        assertTrue(TurnedDigitLines.unaccounted(page, List.of(), Set.of()).isEmpty(), "8 digits in two groups alone");
        List<TurnedDigitLines.Line> lines = TurnedDigitLines.unaccounted(page, List.of(), Set.of(EntityType.SSN));
        assertEquals(1, lines.size());
        assertEquals(Set.of(EntityType.SSN), lines.get(0).labels());
    }

    @Test
    void aLicenceNumberBesideItsLabelIsAnsweredOnlyWhenTheKindIsOn() {
        PageText page = form().turned("Driver's License D1234567 MT", 0.04).page();
        assertEquals(1, TurnedDigitLines.unaccounted(page, List.of(),
                Set.of(EntityType.DRIVERS_LICENSE_NUMBER)).size());
        assertTrue(TurnedDigitLines.unaccounted(page, List.of(), Set.of(EntityType.SSN)).isEmpty(),
                "seven digits and no label of a kind that is on");
    }

    @Test
    void aLabelIsReadEitherWayAlongTheLine() {
        assertEquals(Set.of(EntityType.SSN), TurnedDigitLines.labelsIn(
                List.of("6789", "123-4S-", "Number", "Security", "Social"),
                List.of("dddd", "ddd d| ", "||||||", "||||||||", "||||||"), Set.of(EntityType.SSN)));
    }

    @Test
    void aLabelWhoseOwnValueIsFoundDoesNotNameTheShortCodeAfterIt() {
        Page form = form().turned("Dep. card 4942 6734 3488 1139 auth 601652", 0.04);
        int at = form.at("4942");
        assertTrue(TurnedDigitLines.unaccounted(form.page(), List.of(FindingLocation.textOnly(1, at, at + 19)),
                ALL_ON).isEmpty(), "the card is found; the auth code after it has no label of its own");
    }

    @Test
    void anSsnBesideItsLabelIsAnsweredReadEitherWay() {
        for (String line : List.of("ID chk - SSN 123-4S-6789 ok / JM", "JM / ok 6789 123-4S- SSN - chk ID")) {
            List<TurnedDigitLines.Line> lines = TurnedDigitLines.unaccounted(form().turned(line, 0.04).page(),
                    List.of(), Set.of(EntityType.SSN));
            assertEquals(1, lines.size(), line);
            assertEquals(Set.of(EntityType.SSN), lines.get(0).labels(), line);
        }
    }

    @Test
    void wordsOfLettersBetweenALabelAndItsValueDoNotEndTheLabel() {
        List<TurnedDigitLines.Line> lines = TurnedDigitLines.unaccounted(
                form().turned("SSN on file 123-4S-6789", 0.04).page(), List.of(), Set.of(EntityType.SSN));
        assertEquals(1, lines.size());
    }

    @Test
    void aLabelStuckToItsValueNamesIt() {
        for (String line : List.of("Checked SSN:123-4S-6789", "Verified DL#1234567 MT")) {
            assertEquals(1, TurnedDigitLines.unaccounted(form().turned(line, 0.04).page(), List.of(),
                    Set.of(EntityType.SSN, EntityType.DRIVERS_LICENSE_NUMBER)).size(), line);
        }
    }

    @Test
    void aLabelAfterItsValueNamesIt() {
        List<TurnedDigitLines.Line> lines = TurnedDigitLines.unaccounted(
                form().turned("Checked 123-4S-6789 SSN", 0.04).page(), List.of(), Set.of(EntityType.SSN));
        assertEquals(1, lines.size());
    }

    @Test
    void aLabelBesideAValueAlreadyFoundIsNotAnswered() {
        Page form = form().turned("Driver's License D1234567 MT", 0.04);
        int at = form.at("D1234567");
        assertTrue(TurnedDigitLines.unaccounted(form.page(), List.of(FindingLocation.textOnly(1, at, at + 8)),
                ALL_ON).isEmpty(), "the licence is found; only its label is left");
    }

    private static final Document DOCUMENT = Document.create(
            TenantId.of(UUID.fromString("00000000-0000-0000-0000-00000000d039")), PackageId.generate(),
            FileName.of("case.pdf"), MimeType.pdf(), 100, Checksum.sha256("e".repeat(64)), DocumentType.PDF);

    @AfterEach
    void backToDefault() {
        TurnedDigitLines.on(Boolean.parseBoolean(DetectionSettings.TURNED_DIGITS_TO_PERSON_DEFAULT));
    }

    @Test
    void withTheSwitchOnTheLineGoesToAPersonBoxedWhole() {
        TurnedDigitLines.on(true);
        PageText page = form().turned("Dep. card 4111 1111 1111 1a- auth 482913", 0.04).page();

        List<Finding> out = SensitiveDataDetectionService.turnedDigitsForAPerson(DOCUMENT, Map.of(1, page), List.of(), ALL_ON);

        assertEquals(1, out.size());
        Finding item = out.get(0);
        assertEquals(EntityType.CUSTOM, item.entityType());
        assertEquals(TurnedDigitLines.DETECTOR, item.detectorSource().detectorName());
        assertEquals(FindingPlacement.TURNED_DIGITS_UNREAD, item.placement().reason(), "a reason: a person decides");
        FindingLocation.BoundingBox box = item.location().boundingBox();
        assertTrue(box.left() < 0.05 && box.height() > 0.1, "the box is the whole turned line");
    }

    @Test
    void withTheSwitchOffNothingIsAdded() {
        TurnedDigitLines.on(false);
        PageText page = form().turned("Dep. card 4111 1111 1111 1a- auth 482913", 0.04).page();
        assertTrue(SensitiveDataDetectionService.turnedDigitsForAPerson(DOCUMENT, Map.of(1, page), List.of(), ALL_ON)
                .isEmpty());
    }

    @Test
    void aFindingOnAnotherPageDoesNotTakeTheLine() {
        TurnedDigitLines.on(true);
        Page form = form().turned("Dep. card 4111 1111 1111 1a- auth 482913", 0.04);
        Finding elsewhere = Finding.create(DOCUMENT.tenantId(), DOCUMENT.id(), EntityType.CREDIT_CARD_NUMBER,
                FindingLocation.textOnly(2, 0, form.text.length()), Confidence.of(0.9),
                new DetectorSource("card", "1"), FindingOrigin.of(DetectionPath.TEXT, List.of()));

        assertEquals(1, SensitiveDataDetectionService.turnedDigitsForAPerson(DOCUMENT, Map.of(1, form.page()),
                List.of(elsewhere), ALL_ON).size());
    }
}
