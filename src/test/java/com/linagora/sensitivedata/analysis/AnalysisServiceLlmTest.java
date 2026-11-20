package com.linagora.sensitivedata.analysis;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.Test;

import com.linagora.sensitivedata.api.dto.FileResult;
import com.linagora.sensitivedata.api.dto.FileResult.DetectorState;
import com.linagora.sensitivedata.config.LimitsProperties;
import com.linagora.sensitivedata.config.LlmProperties;
import com.linagora.sensitivedata.config.ScoringProperties;
import com.linagora.sensitivedata.detection.llm.LlmAssessment;
import com.linagora.sensitivedata.detection.llm.LlmDetector;
import com.linagora.sensitivedata.detection.llm.LlmUnavailableException;
import com.linagora.sensitivedata.detection.rules.CreditCardRule;
import com.linagora.sensitivedata.detection.rules.EmailRule;
import com.linagora.sensitivedata.detection.rules.IbanRule;
import com.linagora.sensitivedata.detection.rules.NirRule;
import com.linagora.sensitivedata.detection.rules.PhoneRule;
import com.linagora.sensitivedata.detection.rules.RulesDetector;
import com.linagora.sensitivedata.detection.rules.SirenRule;
import com.linagora.sensitivedata.detection.rules.SiretRule;
import com.linagora.sensitivedata.domain.Category;
import com.linagora.sensitivedata.domain.DetectorName;
import com.linagora.sensitivedata.domain.DocumentText;
import com.linagora.sensitivedata.domain.Level;
import com.linagora.sensitivedata.extraction.ExtractorRegistry;
import com.linagora.sensitivedata.extraction.PlainTextExtractor;
import com.linagora.sensitivedata.scoring.ScoreCalculator;

/** The LLM is simulated: these tests never call a real gateway. */
class AnalysisServiceLlmTest {

    private static final String IBAN_TEXT = "IBAN FR76 3000 6000 0112 3456 7890 189 for the supplier.";
    private static final String NO_PATTERN_TEXT = "The patient follows a long treatment after surgery.";

    private static final Map<String, Integer> WEIGHTS = Map.of("IBAN", 35, "FR_NIR", 45, "PHONE", 5,
            "EMAIL", 5, "CREDIT_CARD", 35, "SIRET", 3, "SIREN", 3);

    /** A fake LLM client: answers, fails or is slow as told. */
    private static final class StubLlm extends LlmDetector {

        private final boolean configured;
        private final LlmAssessment assessment;
        private final LlmUnavailableException failure;
        private final long delayMillis;

        StubLlm(final boolean configured, final LlmAssessment assessment,
                final LlmUnavailableException failure, final long delayMillis) {
            super(new LlmProperties("", "", "stub", 5, 2000));
            this.configured = configured;
            this.assessment = assessment;
            this.failure = failure;
            this.delayMillis = delayMillis;
        }

        static StubLlm answering(final Level level, final Category... categories) {
            return new StubLlm(true, new LlmAssessment(level,
                    categories.length == 0 ? Set.of() : EnumSet.copyOf(List.of(categories)), true), null, 0);
        }

        static StubLlm failing(final LlmUnavailableException failure) {
            return new StubLlm(true, null, failure, 0);
        }

        static StubLlm slow(final long delayMillis) {
            return new StubLlm(true, new LlmAssessment(Level.HIGH, Set.of(), true), null, delayMillis);
        }

        static StubLlm notConfigured() {
            return new StubLlm(false, null, null, 0);
        }

        @Override
        public boolean isConfigured() {
            return configured;
        }

        @Override
        public LlmAssessment assess(final DocumentText text) throws LlmUnavailableException {
            try {
                Thread.sleep(delayMillis);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            if (failure != null) {
                throw failure;
            }
            return assessment;
        }
    }

    private static AnalysisService service(final LlmDetector llm, final int maxTextChars,
            final int maxSeconds) {
        final LimitsProperties limits = new LimitsProperties(50, maxTextChars, maxSeconds, 200);
        final RulesDetector rules = new RulesDetector(List.of(new IbanRule(), new CreditCardRule(),
                new NirRule(), new SiretRule(), new SirenRule(), new PhoneRule(), new EmailRule()));
        return new AnalysisService(new ExtractorRegistry(List.of(new PlainTextExtractor())),
                List.of(rules), new ScoreCalculator(new ScoringProperties(WEIGHTS, 30, 70, 0.10, 10)),
                limits, llm);
    }

    private static FileResult analyze(final AnalysisService service, final String text,
            final AnalysisOptions options) {
        return service.analyze("note.txt", text.getBytes(StandardCharsets.UTF_8), options);
    }

    private static FileResult analyze(final AnalysisService service, final String text) {
        return analyze(service, text, AnalysisOptions.defaults());
    }

    @Test
    void llmHighRaisesTheLevelWhenTheRulesFindNothing() {
        final FileResult result = analyze(service(StubLlm.answering(Level.HIGH, Category.HEALTH), 1_000_000, 60),
                NO_PATTERN_TEXT);

        assertEquals(Level.HIGH, result.level());
        assertTrue(result.score() >= 70);
        assertEquals(DetectorState.ok, result.detectors().get(DetectorName.llm));
        assertNotNull(result.timings().llmMs());
        assertTrue(result.categories().contains(Category.HEALTH));
        assertEquals("Rules and LLM analysis", result.summary());
    }

    @Test
    void llmLowNeverLowersTheLevelFoundByTheRules() {
        final FileResult result = analyze(service(StubLlm.answering(Level.LOW), 1_000_000, 60), IBAN_TEXT);

        assertEquals(Level.MEDIUM, result.level());
        assertEquals(DetectorState.ok, result.detectors().get(DetectorName.llm));
    }

    @Test
    void llmFailureIsReportedAndTheLevelComesFromTheRules() {
        final FileResult result = analyze(
                service(StubLlm.failing(new LlmUnavailableException("gateway error")), 1_000_000, 60), IBAN_TEXT);

        assertEquals(DetectorState.unavailable, result.detectors().get(DetectorName.llm));
        assertEquals(Level.MEDIUM, result.level());
        // D1: an LLM failure keeps the level (it only raises it) but the file is not complete.
        assertFalse(result.complete());
        assertEquals("Rules-only analysis", result.summary());
    }

    @Test
    void llmTimeoutFromTheClientIsReportedAsTimeout() {
        final FileResult result = analyze(
                service(StubLlm.failing(LlmUnavailableException.timeout()), 1_000_000, 60), IBAN_TEXT);

        assertEquals(DetectorState.timeout, result.detectors().get(DetectorName.llm));
        assertEquals(Level.MEDIUM, result.level());
    }

    @Test
    void aLlmThatExceedsTheDocumentTimeLimitIsATimeout() {
        final FileResult result = analyze(service(StubLlm.slow(5000), 1_000_000, 1), IBAN_TEXT);

        assertEquals(DetectorState.timeout, result.detectors().get(DetectorName.llm));
        assertEquals(Level.MEDIUM, result.level());
    }

    @Test
    void notConfiguredIsUnavailableAndNotRequestedIsSkipped() {
        final AnalysisService service = service(StubLlm.notConfigured(), 1_000_000, 60);

        final FileResult notConfigured = analyze(service, IBAN_TEXT);
        assertEquals(DetectorState.unavailable, notConfigured.detectors().get(DetectorName.llm));
        // O4: a gateway that is not configured is a deployment choice, not a failure: still complete.
        assertTrue(notConfigured.complete());
        assertEquals(Level.MEDIUM, notConfigured.level());

        final AnalysisOptions rulesOnly = new AnalysisOptions(Set.of(DetectorName.rules), null, true);
        final FileResult result = analyze(service, IBAN_TEXT, rulesOnly);
        assertEquals(DetectorState.skipped, result.detectors().get(DetectorName.llm));
        assertTrue(result.detectorsNotRun().contains(DetectorName.llm));
    }

    /**
     * O5: the specification (5) and the design (4.3) say a truncated text is analysed by the rules only. The LLM
     * is not run (it used to read excerpts and could raise the level), so fewer excerpts leave for the gateway.
     */
    @Test
    void theLlmIsNotRunOnATruncatedText() {
        final FileResult result = analyze(service(StubLlm.answering(Level.HIGH), 20, 60), NO_PATTERN_TEXT);

        assertTrue(result.truncated());
        assertEquals(DetectorState.skipped, result.detectors().get(DetectorName.llm));
        assertTrue(result.detectorsNotRun().contains(DetectorName.llm));
        assertNull(result.level());
        assertNull(result.score());
        assertFalse(result.complete());
    }

    @Test
    void truncatedTextWithoutFindingAndWithoutLlmHasNoLevel() {
        final FileResult result = analyze(
                service(StubLlm.failing(new LlmUnavailableException("gateway error")), 20, 60), NO_PATTERN_TEXT);

        assertTrue(result.truncated());
        assertNull(result.level());
        assertNull(result.score());
    }

    @Test
    void truncatedTextWithoutFindingAndAnLlmLowHasNoLevel() {
        // The LLM read excerpts only: "LOW" cannot vouch for the part nobody read.
        final FileResult result = analyze(service(StubLlm.answering(Level.LOW), 20, 60), NO_PATTERN_TEXT);

        assertTrue(result.truncated());
        assertNull(result.level());
    }

    @Test
    void theCategoryFilterAppliesToTheLlmCategoriesAndToItsFloor() {
        final AnalysisService service = service(StubLlm.answering(Level.HIGH, Category.HEALTH), 1_000_000, 60);

        final FileResult otherCategory = analyze(service, NO_PATTERN_TEXT,
                new AnalysisOptions(null, Set.of(Category.CONTACT), true));
        assertFalse(otherCategory.categories().contains(Category.HEALTH));
        assertEquals(Level.LOW, otherCategory.level());

        final FileResult sameCategory = analyze(service, NO_PATTERN_TEXT,
                new AnalysisOptions(null, Set.of(Category.HEALTH), true));
        assertTrue(sameCategory.categories().contains(Category.HEALTH));
        assertEquals(Level.HIGH, sameCategory.level());
    }
}
