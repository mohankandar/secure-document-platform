package com.securedoc.platform.ai.analysis;

import com.securedoc.platform.application.port.out.SensitiveContentAnalysisPort;

import com.securedoc.platform.domain.finding.EntityType;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Development fallback that exercises the AI-first application path without pretending
 * to be a language model. It independently scans every page and emits semantic discoveries
 * from full-page context. Production/V1 AI acceptance should use a real local model adapter
 * such as {@link OpenAiCompatibleSensitiveContentAnalysisAdapter} (the one connector, task 0139).
 */
public final class LocalHeuristicSensitiveContentAnalysisAdapter implements SensitiveContentAnalysisPort {

    private static final String NAME = "local-semantic-heuristic";
    private static final String VERSION = "1.1.0";

    private static final Pattern LABELED_SSN = Pattern.compile(
            "(?i)(?:social\\s+security(?:\\s+number)?|ssn)\\s*[:#-]?\\s*(\\d{3}[- ]?\\d{2}[- ]?\\d{4})");
    private static final Pattern LABELED_DOB = Pattern.compile(
            "(?i)(?:date\\s+of\\s+birth|dob|born)\\s*[:#-]?\\s*((?:0?[1-9]|1[0-2])[/-](?:0?[1-9]|[12]\\d|3[01])[/-](?:19|20)\\d{2})");
    private static final Pattern LABELED_CARD = Pattern.compile(
            "(?i)(?:credit\\s+card(?:\\s+number)?|card\\s+number)\\s*[:#-]?\\s*((?:\\d[ -]?){13,19})");
    private static final Pattern LABELED_SCORE = Pattern.compile(
            "(?i)(?:credit\\s+score|fico(?:\\s+score)?|vantage(?:score)?(?:\\s+score)?)\\s*[:#-]?\\s*(\\d{3})");
    private static final Pattern SCORE_TABLE_HEADER = Pattern.compile(
            "(?is)\\bapplicant\\b.{0,160}\\byour\\s+credit\\s+score\\b");
    private static final Pattern SCORE_TABLE_END = Pattern.compile(
            "(?i)\\b(?:what\\s+you\\s+should\\s+know|the\\s+range\\s+of\\s+scores|key\\s+factors|"
                    + "how\\s+can\\s+you\\s+get\\s+more\\s+information)\\b");
    private static final Pattern THREE_DIGIT_NUMBER = Pattern.compile("(?<!\\d)(\\d{3})(?!\\d)");

    /** Each page is searched by itself. */
    @Override
    public boolean mayCoverSeveralPages(com.securedoc.platform.domain.identity.TenantId tenantId) {
        return false;
    }

    @Override
    public AnalysisOutput analyze(AnalysisRequest request) {
        List<DiscoveredSensitiveContent> findings = new ArrayList<>();
        Set<EntityType> enabled = request.policy().enabledEntityTypes();
        for (PageContent page : request.pages()) {
            String text = page.text();
            if (text.isBlank()) {
                continue;
            }
            if (enabled.contains(EntityType.SSN)) {
                collect(text, page.pageNumber(), LABELED_SSN, "SSN", 0.97, findings, false);
            }
            if (enabled.contains(EntityType.DATE_OF_BIRTH)) {
                collect(text, page.pageNumber(), LABELED_DOB, "DATE_OF_BIRTH", 0.94, findings, false);
            }
            if (enabled.contains(EntityType.CREDIT_CARD_NUMBER)) {
                collect(text, page.pageNumber(), LABELED_CARD, "CREDIT_CARD_NUMBER", 0.94, findings, true);
            }
            if (enabled.contains(EntityType.CREDIT_SCORE)) {
                collectScores(text, page.pageNumber(), findings);
            }
        }
        return new AnalysisOutput(findings);
    }

    private void collect(String text, int pageNumber, Pattern pattern, String type, double confidence,
                         List<DiscoveredSensitiveContent> findings, boolean card) {
        Matcher matcher = pattern.matcher(text);
        while (matcher.find()) {
            String matched = matcher.group(1).trim();
            if (card) {
                String digits = matched.replaceAll("[^0-9]", "");
                if (digits.length() < 13 || digits.length() > 19) {
                    continue;
                }
            }
            findings.add(new DiscoveredSensitiveContent(
                    type, pageNumber, matched, matcher.group(), confidence, NAME, VERSION));
        }
    }

    private void collectScores(String text, int pageNumber, List<DiscoveredSensitiveContent> findings) {
        Matcher matcher = LABELED_SCORE.matcher(text);
        while (matcher.find()) {
            int score;
            try {
                score = Integer.parseInt(matcher.group(1));
            } catch (NumberFormatException e) {
                continue;
            }
            if (score >= 300 && score <= 850) {
                findings.add(new DiscoveredSensitiveContent(
                        "CREDIT_SCORE", pageNumber, matcher.group(1), matcher.group(), 0.96, NAME, VERSION));
            }
        }

        String flattened = text.replace('\n', ' ');
        Matcher header = SCORE_TABLE_HEADER.matcher(flattened);
        if (!header.find()) {
            return;
        }
        int start = header.end();
        Matcher end = SCORE_TABLE_END.matcher(text);
        int stop = end.find(start) ? end.start() : Math.min(text.length(), start + 800);

        Matcher score = THREE_DIGIT_NUMBER.matcher(text);
        score.region(start, stop);
        while (score.find()) {
            int numeric;
            try {
                numeric = Integer.parseInt(score.group(1));
            } catch (NumberFormatException e) {
                continue;
            }
            if (numeric < 300 || numeric > 850) {
                continue;
            }
            String value = score.group(1);
            boolean duplicate = findings.stream().anyMatch(existing ->
                    existing.pageNumber() == pageNumber
                            && "CREDIT_SCORE".equals(existing.entityType())
                            && value.equals(existing.matchedText()));
            if (!duplicate) {
                int contextStart = Math.max(0, score.start(1) - 80);
                int contextEnd = Math.min(text.length(), score.end(1) + 80);
                findings.add(new DiscoveredSensitiveContent(
                        "CREDIT_SCORE", pageNumber, value,
                        text.substring(contextStart, contextEnd), 0.94, NAME, VERSION));
            }
        }
    }
}
