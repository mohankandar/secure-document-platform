package com.securedoc.platform.api.observability;

import com.securedoc.platform.application.port.out.PipelineJobRepository;
import com.securedoc.platform.application.settings.DetectionSettings;
import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;

import java.io.IOException;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;

/**
 * Task C3 (design chat 11 Dec 19:48; principle 0 (6)): each detection and redaction setting has one default
 * ({@link DetectionSettings}). The wiring, the adapters and STARTUP_SETTINGS read it from there, so a default can no
 * longer differ between them (the zone-check gap of round 14, 0332 Q1).
 */
class TaskC3DetectionSettingsTest {

    /** Name → default, from the class's constants. */
    private static Map<String, String> settings() throws ReflectiveOperationException {
        Map<String, String> out = new LinkedHashMap<>();
        for (Field f : DetectionSettings.class.getFields()) {
            // Start from the _DEFAULT fields: a setting's own name may end in _VALUE (SAME_VALUE).
            if (!Modifier.isStatic(f.getModifiers()) || !f.getName().endsWith("_DEFAULT")) {
                continue;
            }
            String name = f.getName().substring(0, f.getName().length() - "_DEFAULT".length());
            String key = (String) DetectionSettings.class.getField(name).get(null);
            String def = (String) f.get(null);
            String value = (String) DetectionSettings.class.getField(name + "_VALUE").get(null);
            assertEquals("${" + key + ":" + def + "}", value, name);
            out.put(key, def);
        }
        return out;
    }

    @Test
    void noSourceWritesItsOwnDefaultForTheseSettings() throws Exception {
        Map<String, String> settings = settings();
        // Task 0344: + securedoc.detection.checksum-run.enabled (13 before).
        // Task 0387: + securedoc.detection.near-label-before.enabled and wrapped-label.enabled.
        // Task 0390: + securedoc.detection.zone-row-guard.enabled.
        // Task 0398: + securedoc.detection.mrz-zone-repair.enabled.
        // Task 0395: + securedoc.redaction.same-page-copies.enabled.
        // Task 0380: + securedoc.detection.near-card-copy.enabled.
        // Task 0382: + securedoc.detection.labelled-card-fails-luhn.enabled.
        // Owner 14 Dec: + securedoc.detection.id-pages-to-person.enabled.
        // Task 0358: + securedoc.detection.sideways-text.enabled.
        // W10 cause 2: + securedoc.detection.card-context-words.enabled.
        // Task 0378: + securedoc.detection.partial-date-of-birth.enabled.
        // Task 0377: + securedoc.detection.unreadable-date-of-birth.enabled; 0394: + cover-margin-trim; 0396: + near-miss-prose.
        // W10 cause 3: + securedoc.detection.card-row-date.enabled.
        // Spent labels (w10 cause 4): + securedoc.detection.spent-label.enabled.
        // W10 (ts1w-33): + securedoc.detection.washington-licence.enabled.
        // W10 (ts1w-05): + securedoc.detection.two-digit-birth-year.enabled.
        // W10 (ts1w-48): + securedoc.detection.masked-card-own-text.enabled.
        // W10 (ts1w-25): + securedoc.detection.field-label-double-mark.enabled.
        // W10 (ts1w-25): + securedoc.detection.card-digits-agree.enabled.
        // W10 (ts1w-13): + securedoc.detection.label-field-word.enabled.
        // W10 (ts1w-02): + securedoc.detection.wrapped-label-stray-letter.enabled.
        // W10 (owner 14 Dec 14:30): + securedoc.detection.ssn-named-kind-quote.enabled.
        // W10 (ts1w-39): + securedoc.detection.hyphen-label-words.enabled.
        // W10 (ts1w-13 NV): + securedoc.detection.wrapped-label-upright-only.enabled.
        // Owner guardrail 14 Dec 15:52: + securedoc.redaction.final-check-every-page.enabled.
        // T37: + securedoc.redaction.turned-card-covers.enabled. T41: + securedoc.detection.vision-other-names.enabled.
        // Check 1 (design chat 15 Dec 00:17/00:47): + card-stops-at-date, label-phrase-head, label-hash-misread.
        // Check 1 (design chat 15 Dec 01:47): + card-border-bar, spent-label-near.
        // Check 1 (design chat 15 Dec 04:27): + licence-any-format.
        // Check 1 (design chat 15 Dec 06:03): + final-cover-spends, card-stray-dot.
        assertEquals(58, settings.size(), settings.keySet().toString());
        Path backend = Path.of("").toAbsolutePath().getParent();
        List<String> found = new ArrayList<>();
        try (Stream<Path> files = Files.walk(backend)) {
            for (Path file : files.filter(p -> p.toString().endsWith(".java"))
                    .filter(p -> p.toString().replace('\\', '/').contains("/src/main/java/")).toList()) {
                String text = read(file);
                for (String key : settings.keySet()) {
                    if (text.contains("\"${" + key + ":") || text.contains("getProperty(\"" + key + "\"")) {
                        found.add(backend.relativize(file) + " writes its own default for " + key);
                    }
                }
            }
        }
        assertEquals(List.of(), found);
    }

    @Test
    void theStartLineShowsEachDefaultAndReadsTheSameName() throws Exception {
        String line = new OperationsLogLines(new MockEnvironment(), mock(PipelineJobRepository.class)).startupSettingsLine();
        assertTrue(line.contains(" sameValue=off"), line);
        assertTrue(line.contains(" nearCardCopy=off"), line);
        assertTrue(line.contains(" labelledCardFailsLuhn=off"), line);
        assertTrue(line.contains(" partialDateOfBirth=off"), line);
        assertTrue(line.contains(" unreadableDateOfBirth=off"), line);
        assertTrue(line.contains(" coverMarginTrim=off"), line);
        assertTrue(line.contains(" nearMissProse=off"), line);
        assertTrue(line.contains(" otherLabelBeatsShape=off"), line);
        assertTrue(line.contains(" cardContextWords=off"), line);
        assertTrue(line.contains(" cardRowDate=off"), line);
        assertTrue(line.contains(" washingtonLicence=off"), line);
        assertTrue(line.contains(" twoDigitBirthYear=off"), line);
        assertTrue(line.contains(" maskedCardOwnText=off"), line);
        assertTrue(line.contains(" fieldLabelDoubleMark=off"), line);
        assertTrue(line.contains(" cardDigitsAgree=off"), line);
        assertTrue(line.contains(" cardContextProposals=off"), line);
        assertTrue(line.contains(" ssnNamedKindQuote=off"), line);
        assertTrue(line.contains(" labelFieldWord=off"), line);
        assertTrue(line.contains(" wrappedLabelStrayLetter=off"), line);
        assertTrue(line.contains(" wrappedLabelUprightOnly=off"), line);
        assertTrue(line.contains(" visionCardBoxTrim=off"), line);
        assertTrue(line.contains(" hyphenLabelWords=off"), line);
        assertTrue(line.contains(" burnTurnedWords=off"), line);
        assertTrue(line.contains(" dateRole=off"), line);
        assertTrue(line.contains(" dateOfBirthPlace=off"), line);
        assertTrue(line.contains(" checksumRun=off"), line);
        assertTrue(line.contains(" nearLabelAfter=off"), line);
        assertTrue(line.contains(" nearLabelBefore=off"), line);
        assertTrue(line.contains(" wrappedLabel=off"), line);
        assertTrue(line.contains(" sidewaysText=off"), line);
        assertTrue(line.contains(" spentLabel=off"), line);
        assertTrue(line.contains(" evidenceRecord=off"), line);
        assertTrue(line.contains(" contextLayer=off"), line);
        assertTrue(line.contains(" contextRegions=READER_LINES"), line);
        assertTrue(line.contains(" spacedLicence=on"), line);
        assertTrue(line.contains(" idPagesToPerson=on"), line);
        assertTrue(line.contains(" beforeReviewReading=off"), line);
        assertTrue(line.contains(" finalCheckEveryPage=off"), line);
        assertTrue(line.contains(" turnedLineCopies=off"), line);
        assertTrue(line.contains(" zoneRowGuard=off"), line);
        assertTrue(line.contains(" turnedText=on"), line);
        assertTrue(line.contains(" reading=STANDARD"), line);
        assertTrue(line.contains(" finalCheckVision=on"), line);
        assertTrue(line.contains(" mrzZoneRepair=off"), line);
        assertTrue(line.contains(" samePageCopies=off"), line);
        assertTrue(line.contains(" turnedCardCovers=off"), line);
        assertTrue(line.contains(" visionOtherNames=off"), line);
        assertTrue(line.contains(" cardStopsAtDate=off"), line);
        assertTrue(line.contains(" labelPhraseHead=off"), line);
        assertTrue(line.contains(" labelHashMisread=off"), line);
        assertTrue(line.contains(" cardBorderBar=off"), line);
        assertTrue(line.contains(" spentLabelNear=off"), line);
        assertTrue(line.contains(" licenceAnyFormat=off"), line);
        assertTrue(line.contains(" finalCoverSpends=off"), line);
        assertTrue(line.contains(" cardStrayDot=off"), line);
        assertTrue(line.contains(" labelGrammar=off"), line);
        assertTrue(line.contains(" labelGrammarModifierAside=off"), line);
        assertTrue(line.contains(" labelMisreadTable=off"), line);

        MockEnvironment flipped = new MockEnvironment();
        for (var e : settings().entrySet()) {
            String opposite = switch (e.getValue()) {
                case "true" -> "false";
                case "false" -> "true";
                case "reader-lines" -> "docling";
                case "STANDARD" -> "PYTHON";
                default -> throw new AssertionError(e.getKey());
            };
            flipped.setProperty(e.getKey(), opposite);
        }
        String other = new OperationsLogLines(flipped, mock(PipelineJobRepository.class)).startupSettingsLine();
        for (String part : List.of(" sameValue=on", " otherLabelBeatsShape=on", " dateRole=on", " dateOfBirthPlace=on",
                " evidenceRecord=on", " contextLayer=on", " contextRegions=DOCLING", " spacedLicence=off", " idPagesToPerson=off", " cardContextWords=on", " cardRowDate=on", " maskedCardOwnText=on", " twoDigitBirthYear=on", " washingtonLicence=on", " fieldLabelDoubleMark=on", " cardDigitsAgree=on", " cardContextProposals=on", " visionCardBoxTrim=on", " labelFieldWord=on", " wrappedLabelStrayLetter=on", " wrappedLabelUprightOnly=on", " ssnNamedKindQuote=on", " hyphenLabelWords=on", " burnTurnedWords=on",
                " beforeReviewReading=on", " finalCheckEveryPage=on", " turnedLineCopies=on", " coverMarginTrim=on", " nearMissProse=on", " zoneRowGuard=on", " spentLabel=on", " turnedText=off", " reading=PYTHON", " mrzZoneRepair=on", " samePageCopies=on",
                " turnedCardCovers=on", " visionOtherNames=on", " cardStopsAtDate=on", " labelPhraseHead=on", " labelHashMisread=on", " cardBorderBar=on", " spentLabelNear=on", " licenceAnyFormat=on", " finalCoverSpends=on", " cardStrayDot=on", " labelGrammar=on", " labelGrammarModifierAside=on", " labelMisreadTable=on", " finalCheckVision=off-for-tests")) {
            assertTrue(other.contains(part), part + " in " + other);
        }
    }

    private static String read(Path file) {
        try {
            return Files.readString(file, StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new IllegalStateException(file.toString(), e);
        }
    }
}
