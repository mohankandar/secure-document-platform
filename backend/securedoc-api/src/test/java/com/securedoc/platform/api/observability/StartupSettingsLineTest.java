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
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;

/**
 * Each detection and redaction setting has one default ({@link DetectionSettings}). The wiring, the adapters and
 * STARTUP_SETTINGS read it from there, so a default can't differ between them.
 */
class StartupSettingsLineTest {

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
        // Every setting DetectionSettings names; a built-in rule has none.
        assertEquals(76, settings.size(), settings.keySet().toString());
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
        assertTrue(line.contains(" partialDateOfBirth=off"), line);
        assertTrue(line.contains(" unreadableDateOfBirth=off"), line);
        assertTrue(line.contains(" coverMarginTrim=off"), line);
        assertTrue(line.contains(" otherLabelBeatsShape=off"), line);
        assertTrue(line.contains(" cardContextWords=off"), line);
        assertTrue(line.contains(" spacedAccount=on"), line);
        assertTrue(line.contains(" accountWithLetters=on"), line);
        assertTrue(line.contains(" washingtonLicence=off"), line);
        assertTrue(line.contains(" twoDigitBirthYear=off"), line);
        assertTrue(line.contains(" heldCoverWholeValue=on"), line);
        assertTrue(line.contains(" heldBoxOntoRowValue=on"), line);
        assertTrue(line.contains(" lookAlikeDigitsToPerson=on"), line);
        assertTrue(line.contains(" valueAcrossMarks=on"), line);
        assertTrue(line.contains(" idDateForms=on"), line);
        assertTrue(line.contains(" gluedLabelValue=on"), line);
        assertTrue(line.contains(" titleNumber=on"), line);
        assertTrue(line.contains(" scoreByItsBureau=on"), line);
        assertTrue(line.contains(" scoreColumnRows=on"), line);
        assertTrue(line.contains(" letterPairMisreads=on"), line);
        assertTrue(line.contains(" boxOnLettersToPerson=on"), line);
        assertTrue(line.contains(" contextRowPlacement=on"), line);
        assertTrue(line.contains(" licenceWordOnLicence=on"), line);
        assertTrue(line.contains(" fieldNumberVouches=on"), line);
        assertTrue(line.contains(" lastFourForms=on"), line);
        assertTrue(line.contains(" maskedCardOwnText=off"), line);
        assertTrue(line.contains(" cardDigitsAgree=off"), line);
        assertTrue(line.contains(" cardContextProposals=off"), line);
        assertTrue(line.contains(" monthNameDashDate=on"), line);
        assertTrue(line.contains(" scoreModelNumber=on"), line);
        assertTrue(line.contains(" captionValueNotRead=on"), line);
        assertTrue(line.contains(" idTwoReaders=on"), line);
        assertTrue(line.contains(" finalCheckOtherDate=on"), line);
        assertTrue(line.contains(" ssnNamedKindQuote=off"), line);
        assertTrue(line.contains(" visionCardBoxTrim=off"), line);
        assertTrue(line.contains(" burnTurnedWords=off"), line);
        assertTrue(line.contains(" dateRole=off"), line);
        assertTrue(line.contains(" checksumRun=off"), line);
        assertTrue(line.contains(" sidewaysText=off"), line);
        assertTrue(line.contains(" evidenceRecord=off"), line);
        assertTrue(line.contains(" contextLayer=off"), line);
        assertTrue(line.contains(" contextRegions=READER_LINES"), line);
        assertTrue(line.contains(" spacedLicence=on"), line);
        assertTrue(line.contains(" idPagesToPerson=on"), line);
        assertTrue(line.contains(" mergeKeepsCover=on"), line);
        assertTrue(line.contains(" columnHeaderWords=on"), line);
        assertTrue(line.contains(" labelInsideCaption=on"), line);
        assertTrue(line.contains(" slashedLabelAfterValue=on"), line);
        assertTrue(line.contains(" slantedTextToPerson=on"), line);
        assertTrue(line.contains(" doubtfulReadingToPerson=on"), line);
        assertTrue(line.contains(" inkWithoutWordsToPerson=on"), line);
        assertTrue(line.contains(" turnedDigitsToPerson=on"), line);
        assertTrue(line.contains(" beforeReviewReading=off"), line);
        assertTrue(line.contains(" finalCheckEveryPage=on"), line);
        assertTrue(line.contains(" finalCheckLabelsUnderCovers=on"), line);
        assertTrue(line.contains(" mrzHoldBox=on"), line);
        assertTrue(line.contains(" turnedLineCopies=off"), line);
        assertTrue(line.contains(" zoneRowGuard=off"), line);
        assertTrue(line.contains(" turnedText=on"), line);
        assertTrue(line.contains(" reading=PYTHON"), line);
        assertTrue(line.contains(" finalCheckVision=on"), line);
        assertTrue(line.contains(" mrzZoneRepair=off"), line);
        assertTrue(line.contains(" samePageCopies=off"), line);
        assertTrue(line.contains(" turnedCardCovers=off"), line);
        assertTrue(line.contains(" visionOtherNames=off"), line);
        assertTrue(line.contains(" cardStopsAtDate=off"), line);
        assertTrue(line.contains(" cardBorderBar=off"), line);
        assertTrue(line.contains(" licenceAnyFormat=off"), line);
        assertTrue(line.contains(" finalCoverSpends=off"), line);
        assertTrue(line.contains(" cardStrayDot=off"), line);
        assertTrue(line.contains(" licenceLetterDash=on"), line);
        assertTrue(line.contains(" aboveCaptionOnly=on"), line);
        assertTrue(line.contains(" strayMark=on"), line);
        assertTrue(line.contains(" dateStrayMark=on"), line);
        assertTrue(line.contains(" cardColumnGap=off"), line);
        for (String builtIn : List.of("nearMissProse", "cardRowDate", "fieldLabelDoubleMark", "labelFieldWord", "wrappedLabelStrayLetter", "wrappedLabelUprightOnly", "hyphenLabelWords", "dateOfBirthPlace", "nearLabelAfter", "nearLabelBefore", "wrappedLabel", "spentLabel", "labelPhraseHead", "labelHashMisread", "spentLabelNear", "labelGrammar", "labelGrammarModifierAside", "labelMisreadTable")) {
            assertFalse(line.contains(" " + builtIn + "="), builtIn + " is built in, no setting: " + line);
        }

        MockEnvironment flipped = new MockEnvironment();
        for (var e : settings().entrySet()) {
            String opposite = switch (e.getValue()) {
                case "true" -> "false";
                case "false" -> "true";
                case "reader-lines" -> "docling";
                case "PYTHON" -> "STANDARD";
                default -> throw new AssertionError(e.getKey());
            };
            flipped.setProperty(e.getKey(), opposite);
        }
        String other = new OperationsLogLines(flipped, mock(PipelineJobRepository.class)).startupSettingsLine();
        for (String part : List.of(" sameValue=on", " otherLabelBeatsShape=on", " dateRole=on",
                " evidenceRecord=on", " contextLayer=on", " contextRegions=DOCLING", " spacedLicence=off", " idPagesToPerson=off", " slantedTextToPerson=off", " labelInsideCaption=off", " slashedLabelAfterValue=off", " mergeKeepsCover=off", " columnHeaderWords=off", " scoreByItsBureau=off", " scoreColumnRows=off", " letterPairMisreads=off", " fieldNumberVouches=off", " boxOnLettersToPerson=off", " cardContextWords=on", " maskedCardOwnText=on", " twoDigitBirthYear=on", " heldCoverWholeValue=off", " lookAlikeDigitsToPerson=off", " heldBoxOntoRowValue=off", " washingtonLicence=on", " cardDigitsAgree=on", " cardContextProposals=on", " visionCardBoxTrim=on", " ssnNamedKindQuote=on", " burnTurnedWords=on", " valueAcrossMarks=off", " idDateForms=off", " spacedAccount=off", " monthNameDashDate=off", " scoreModelNumber=off", " gluedLabelValue=off", " titleNumber=off", " licenceWordOnLicence=off", " lastFourForms=off", " accountWithLetters=off",
                " beforeReviewReading=on", " finalCheckEveryPage=off", " finalCheckLabelsUnderCovers=off", " finalCheckOtherDate=off", " idTwoReaders=off", " captionValueNotRead=off", " mrzHoldBox=off", " doubtfulReadingToPerson=off", " contextRowPlacement=off", " inkWithoutWordsToPerson=off", " turnedDigitsToPerson=off", " turnedLineCopies=on", " coverMarginTrim=on", " zoneRowGuard=on", " turnedText=off", " reading=STANDARD", " mrzZoneRepair=on", " samePageCopies=on",
                " turnedCardCovers=on", " visionOtherNames=on", " cardStopsAtDate=on", " cardBorderBar=on", " licenceAnyFormat=on", " finalCoverSpends=on", " cardStrayDot=on", " cardColumnGap=on", " licenceLetterDash=off", " aboveCaptionOnly=off", " strayMark=off", " dateStrayMark=off", " finalCheckVision=off-for-tests")) {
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
