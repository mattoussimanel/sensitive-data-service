package com.linagora.sensitivedata.analysis;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.Test;

import com.linagora.sensitivedata.api.dto.FileResult;
import com.linagora.sensitivedata.api.dto.FileResult.DetectorState;
import com.linagora.sensitivedata.config.LimitsProperties;
import com.linagora.sensitivedata.config.LlmProperties;
import com.linagora.sensitivedata.config.ScoringProperties;
import com.linagora.sensitivedata.detection.Detector;
import com.linagora.sensitivedata.detection.DetectorUnavailableException;
import com.linagora.sensitivedata.detection.llm.LlmDetector;
import com.linagora.sensitivedata.detection.rules.EmailRule;
import com.linagora.sensitivedata.detection.rules.RulesDetector;
import com.linagora.sensitivedata.domain.DetectorName;
import com.linagora.sensitivedata.domain.DocumentText;
import com.linagora.sensitivedata.domain.EntityType;
import com.linagora.sensitivedata.domain.Match;
import com.linagora.sensitivedata.extraction.ExtractorRegistry;
import com.linagora.sensitivedata.extraction.PlainTextExtractor;
import com.linagora.sensitivedata.scoring.ScoreCalculator;

/** The NER is simulated by a stub detector named {@code ner}. */
class AnalysisServiceNerTest {

    private static final String TEXT = "Contact: camille@example.org, Camille Moreau, 12 rue des Lilas.";

    private static final Map<String, Integer> WEIGHTS = Map.of("EMAIL", 5, "PERSON", 8, "ADDRESS", 8);

    private static final class StubNer implements Detector {

        private final boolean available;
        private final DetectorUnavailableException failure;

        StubNer(final boolean available, final DetectorUnavailableException failure) {
            this.available = available;
            this.failure = failure;
        }

        @Override
        public DetectorName name() {
            return DetectorName.ner;
        }

        @Override
        public boolean isAvailable() {
            return available;
        }

        @Override
        public List<Match> detect(final DocumentText text) {
            if (failure != null) {
                throw failure;
            }
            return List.of(new Match(EntityType.PERSON, 1, 31, 45, 0.9));
        }
    }

    private static AnalysisService service(final Detector ner, final int maxTextChars) {
        final LimitsProperties limits = new LimitsProperties(50, maxTextChars, 60, 200);
        final RulesDetector rules = new RulesDetector(List.of(new EmailRule()));
        return new AnalysisService(new ExtractorRegistry(List.of(new PlainTextExtractor())),
                List.of(rules, ner), new ScoreCalculator(new ScoringProperties(WEIGHTS, 30, 70, 0.10, 10)),
                limits, new LlmDetector(new LlmProperties("", "", "m", 5, 2000)));
    }

    private static FileResult analyze(final AnalysisService service, final AnalysisOptions options) {
        return service.analyze("note.txt", TEXT.getBytes(StandardCharsets.UTF_8), options);
    }

    @Test
    void nerMatchesAreAddedToTheFindingsAndTheScore() {
        final FileResult result = analyze(service(new StubNer(true, null), 1_000_000), AnalysisOptions.defaults());

        assertEquals(DetectorState.ok, result.detectors().get(DetectorName.ner));
        assertTrue(result.findings().stream().anyMatch(f -> f.type() == EntityType.PERSON
                && f.detector() == DetectorName.ner));
        assertEquals(13, result.score());
        assertNotNull(result.timings().nerMs());
        assertEquals("Rules and NER analysis", result.summary());
    }

    @Test
    void anUnavailableNerIsReportedAndTheRulesStillRun() {
        final FileResult result = analyze(service(new StubNer(false, null), 1_000_000), AnalysisOptions.defaults());

        assertEquals(DetectorState.unavailable, result.detectors().get(DetectorName.ner));
        assertEquals(DetectorState.ok, result.detectors().get(DetectorName.rules));
        assertEquals(5, result.score());
        assertEquals("Rules-only analysis", result.summary());
    }

    @Test
    void aNerTimeoutAndAFailureAreDistinguished() {
        assertEquals(DetectorState.timeout, analyze(
                service(new StubNer(true, DetectorUnavailableException.timeout()), 1_000_000),
                AnalysisOptions.defaults()).detectors().get(DetectorName.ner));
        assertEquals(DetectorState.unavailable, analyze(
                service(new StubNer(true, new DetectorUnavailableException("container error")), 1_000_000),
                AnalysisOptions.defaults()).detectors().get(DetectorName.ner));
    }

    @Test
    void onlyAnUnavailableNerRequestedSkipsTheFile() {
        final FileResult result = analyze(service(new StubNer(false, null), 1_000_000),
                new AnalysisOptions(Set.of(DetectorName.ner), null, true));

        assertEquals(FileResult.Status.skipped, result.status());
        assertEquals("no requested detector available", result.reason());
    }

    @Test
    void overTheTextLimitOnlyTheRulesRun() {
        final FileResult result = analyze(service(new StubNer(true, null), 20), AnalysisOptions.defaults());

        assertTrue(result.truncated());
        assertEquals(DetectorState.skipped, result.detectors().get(DetectorName.ner));
        assertTrue(result.detectorsNotRun().contains(DetectorName.ner));
    }
}
