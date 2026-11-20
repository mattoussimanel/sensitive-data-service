package com.linagora.sensitivedata.analysis;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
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
        assertTrue(result.complete());
        assertNotNull(result.timings().nerMs());
        assertEquals("Rules and NER analysis", result.summary());
    }

    @Test
    void anUnavailableNerIsReportedAndTheRulesStillRun() {
        final FileResult result = analyze(service(new StubNer(false, null), 1_000_000), AnalysisOptions.defaults());

        assertEquals(DetectorState.unavailable, result.detectors().get(DetectorName.ner));
        assertEquals(DetectorState.ok, result.detectors().get(DetectorName.rules));
        // Decision D1: the NER was asked for and did not run, so there is no score and no level.
        assertNull(result.score());
        assertNull(result.level());
        assertFalse(result.complete());
        assertTrue(result.findings().stream().anyMatch(f -> f.type() == EntityType.EMAIL),
                "the findings of the rules stay visible");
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

    /**
     * Specification 6.2: a document "analysed insufficiently is never LOW". A requested detector that did not
     * finish (here the NER, so no name and no address was looked for) must not leave a level that says "little
     * personal data": the answer keeps the states, but no score and no level.
     */
    @Test
    void aRequestedNerThatDidNotFinishNeverLeavesALowLevel() {
        final FileResult timedOut = analyze(
                service(new StubNer(true, DetectorUnavailableException.timeout()), 1_000_000),
                AnalysisOptions.defaults());
        final FileResult unavailable = analyze(service(new StubNer(false, null), 1_000_000),
                AnalysisOptions.defaults());

        assertEquals(DetectorState.timeout, timedOut.detectors().get(DetectorName.ner));
        assertEquals(DetectorState.ok, timedOut.detectors().get(DetectorName.rules));
        assertNull(timedOut.level(), "NER timeout, rules done: no level, but got " + timedOut.level());
        assertNull(timedOut.score());
        assertEquals(DetectorState.unavailable, unavailable.detectors().get(DetectorName.ner));
        assertNull(unavailable.level(), "NER unavailable, rules done: no level, but got " + unavailable.level());
        assertNull(unavailable.score());
        assertFalse(timedOut.complete());
        assertFalse(unavailable.complete());
    }

    /** O1: a truncated text only runs the rules, the NER is not run, so the file is not complete. */
    @Test
    void aTruncatedTextWithTheNerRequestedHasNoLevelButKeepsItsFindings() {
        final FileResult result = analyze(service(new StubNer(true, null), 20), AnalysisOptions.defaults());

        assertTrue(result.truncated());
        assertFalse(result.complete());
        assertNull(result.level());
        assertNull(result.score());
        assertTrue(result.findings().stream().anyMatch(f -> f.type() == EntityType.EMAIL));
    }

    /** Asking only for the rules reads the whole text: nothing is missing, the file is complete. */
    @Test
    void askingOnlyForTheRulesIsCompleteEvenWhenTheNerIsDown() {
        final FileResult result = analyze(service(new StubNer(false, null), 1_000_000),
                new AnalysisOptions(Set.of(DetectorName.rules), null, true));

        assertTrue(result.complete());
    }

    /** The partial results are kept: the findings of a detector that did finish stay in the answer. */
    @Test
    void theFindingsOfTheDetectorsThatFinishedStayVisibleWhenAnotherOneTimesOut() {
        final FileResult result = analyze(
                service(new StubNer(true, DetectorUnavailableException.timeout()), 1_000_000),
                AnalysisOptions.defaults());

        assertFalse(result.findings().isEmpty());
        assertEquals(DetectorState.timeout, result.detectors().get(DetectorName.ner));
    }

    /** The counterpart: a detector that was not requested is not a failure, the level stays (must keep passing). */
    @Test
    void aNerThatWasNotRequestedDoesNotRemoveTheLevel() {
        final FileResult result = analyze(service(new StubNer(false, null), 1_000_000),
                new AnalysisOptions(Set.of(DetectorName.rules), null, true));

        assertEquals(DetectorState.skipped, result.detectors().get(DetectorName.ner));
        assertEquals(5, result.score());
        assertNotNull(result.level());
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
