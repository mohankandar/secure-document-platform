package com.securedoc.platform.api.detection;

import com.securedoc.platform.ai.analysis.LocalHeuristicSensitiveContentAnalysisAdapter;
import com.securedoc.platform.ai.analysis.OpenAiCompatibleSensitiveContentAnalysisAdapter;
import com.securedoc.platform.ai.analysis.SensitiveContentPromptBuilder;
import com.securedoc.platform.ai.analysis.VisionModelAdapter;
import com.securedoc.platform.application.detection.service.EmptyAnswerCheck;
import com.securedoc.platform.application.detection.service.SensitiveDataDetectionService;
import com.securedoc.platform.application.port.out.SensitiveDataValidationPort.ValidationOutcome;
import com.securedoc.platform.application.secondcheck.FinalPatternCheck;
import com.securedoc.platform.application.secondcheck.SecondCheck;
import com.securedoc.platform.domain.finding.DetectorSource;
import org.junit.jupiter.api.Test;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Task 0150 (D21): the longest detector version every reader can store fits {@code findings.detector_version}.
 * The AI text reader's "1.5.0;validation=SUPPORTS;plausibility=PASS;label=OWN" (53) did not fit the old 50 and
 * stopped three cases.
 */
class DetectorVersionLengthTest {

    /** Every version an AI text answer can carry (text prompt, names, second check, summary, known names, local). */
    private static final List<String> AI_VERSIONS = List.of(
            OpenAiCompatibleSensitiveContentAnalysisAdapter.VERSION,
            LocalHeuristicSensitiveContentAnalysisAdapter.VERSION,
            SensitiveContentPromptBuilder.NAMES_VERSION,
            SensitiveContentPromptBuilder.SECOND_CHECK_VERSION,
            SensitiveContentPromptBuilder.SUMMARY_VERSION,
            SensitiveContentPromptBuilder.KNOWN_NAMES_VERSION);

    /** The page checks' reasons (SensitiveDataDetectionService.aiPagesForAPerson, EmptyAnswerCheck, VisionFindings). */
    private static final List<String> PAGE_CHECK_REASONS = List.of(
            "AI_ANSWER_NOT_USABLE", "AI_NOT_CONFIGURED", EmptyAnswerCheck.LONG_PAGE, EmptyAnswerCheck.INSTRUCTIONS,
            "TEXT_NOT_READABLE", "GROUP_INCOMPLETE", "PAGE_CHECK", "ITEM_NOT_PLACED",
            com.securedoc.platform.domain.vision.VisionPageResult.READ_IN_PART);

    @Test
    void theDomainLimitIsTheColumnWidth() throws Exception {
        try (InputStream in = getClass().getResourceAsStream("/db/changelog/101-detector-version-120.xml")) {
            assertThat(in).as("changelog 101 on the class path").isNotNull();
            String changelog = new String(in.readAllBytes(), StandardCharsets.UTF_8);
            assertThat(changelog).contains("ALTER COLUMN detector_version TYPE VARCHAR("
                    + DetectorSource.MAX_VERSION_LENGTH + ")");
        }
    }

    @Test
    void theOwnersCaseIsTheVersionThatDidNotFit() {
        String d21 = SensitiveDataDetectionService.aiFindingVersion(
                OpenAiCompatibleSensitiveContentAnalysisAdapter.VERSION, ValidationOutcome.SUPPORTS, false, true);
        assertThat(d21).isEqualTo("1.5.0;validation=SUPPORTS;plausibility=PASS;label=OWN").hasSize(53);
        assertThat(new DetectorSource("ai", d21).version()).isEqualTo(d21);
    }

    @Test
    void everyAiFindingVersionFits() {
        List<String> built = new ArrayList<>();
        for (String version : AI_VERSIONS) {
            for (ValidationOutcome outcome : ValidationOutcome.values()) {
                for (boolean hold : new boolean[]{false, true}) {
                    for (boolean ownLabel : new boolean[]{false, true}) {
                        built.add(SensitiveDataDetectionService.aiFindingVersion(version, outcome, hold, ownLabel));
                    }
                }
            }
        }
        assertThat(built).hasSize(AI_VERSIONS.size() * ValidationOutcome.values().length * 4);
        built.forEach(DetectorVersionLengthTest::fits);
    }

    @Test
    void anAnalyzerVersionTooLongIsCutButKeepsItsMarks() {
        String built = SensitiveDataDetectionService.aiFindingVersion(
                "z".repeat(200), ValidationOutcome.NOT_APPLICABLE, true, true);
        fits(built);
        assertThat(built).hasSize(DetectorSource.MAX_VERSION_LENGTH)
                .contains("~;validation=NOT_APPLICABLE;plausibility=HOLD").endsWith(";label=OWN");
    }

    @Test
    void visionVersionsFit() {
        fits(VisionModelAdapter.PROMPT_VERSION);
        fits(VisionModelAdapter.SECOND_CHECK_VERSION);
        // A model's stated version may be up to 128 characters (AiModel); VisionFindings cuts it to fit.
        fits(DetectorSource.fitted("v".repeat(128)));
    }

    @Test
    void theFinalCheckWithEveryKindFits() {
        String all = FinalPatternCheck.versionFor(new LinkedHashSet<>(FinalPatternCheck.allKindCodes()));
        fits(all);
        assertThat(all.split(",")).hasSizeGreaterThan(1);
    }

    @Test
    void theSecondCheckWithEveryKindFits() {
        fits(SecondCheck.versionFor(new LinkedHashSet<>(SecondCheck.allKindCodes())));
    }

    @Test
    void pageChecksAndFixedVersionsFit() {
        PAGE_CHECK_REASONS.forEach(DetectorVersionLengthTest::fits);
        fits("1.4.0;unresolved-field"); // the OCR field guard
        fits("merged-v1");
    }

    private static void fits(String version) {
        assertThat(version.length()).as(version).isLessThanOrEqualTo(DetectorSource.MAX_VERSION_LENGTH);
        assertThat(new DetectorSource("any", version).version()).isEqualTo(version);
    }
}
