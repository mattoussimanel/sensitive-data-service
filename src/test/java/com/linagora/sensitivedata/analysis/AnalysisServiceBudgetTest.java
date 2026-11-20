package com.linagora.sensitivedata.analysis;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.concurrent.BrokenBarrierException;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.BiConsumer;

import org.junit.jupiter.api.Test;

import com.linagora.sensitivedata.api.dto.FileResult;
import com.linagora.sensitivedata.api.dto.FileResult.DetectorState;
import com.linagora.sensitivedata.config.LimitsProperties;
import com.linagora.sensitivedata.config.LlmProperties;
import com.linagora.sensitivedata.config.ScoringProperties;
import com.linagora.sensitivedata.detection.Detector;
import com.linagora.sensitivedata.detection.DetectorUnavailableException;
import com.linagora.sensitivedata.detection.llm.LlmDetector;
import com.linagora.sensitivedata.detection.rules.Rule;
import com.linagora.sensitivedata.detection.rules.RulesDetector;
import com.linagora.sensitivedata.domain.PageText;
import com.linagora.sensitivedata.domain.DetectorName;
import com.linagora.sensitivedata.domain.DocumentText;
import com.linagora.sensitivedata.domain.EntityType;
import com.linagora.sensitivedata.domain.Match;
import com.linagora.sensitivedata.extraction.ExtractorRegistry;
import com.linagora.sensitivedata.extraction.PlainTextExtractor;
import com.linagora.sensitivedata.scoring.ScoreCalculator;

/**
 * D4: the detectors run at the same time under one time budget for the document (design 4, step 4), and a
 * detector that times out or fails keeps what it had already found (specification 5, "partial response flagged").
 */
class AnalysisServiceBudgetTest {

    private static final Map<String, Integer> WEIGHTS = Map.of("PERSON", 10, "EMAIL", 5);

    /** A detector whose work is given by the test; it can hand over matches before it finishes. */
    private static final class Stub implements Detector {

        private final DetectorName name;
        private final BiConsumer<DocumentText, Collection<Match>> work;
        private final boolean distinct;

        Stub(final DetectorName name, final BiConsumer<DocumentText, Collection<Match>> work, final boolean distinct) {
            this.name = name;
            this.work = work;
            this.distinct = distinct;
        }

        static Stub of(final DetectorName name, final BiConsumer<DocumentText, Collection<Match>> work) {
            return new Stub(name, work, false);
        }

        @Override
        public DetectorName name() {
            return name;
        }

        @Override
        public List<Match> detect(final DocumentText text) {
            final List<Match> found = new ArrayList<>();
            work.accept(text, found);
            return found;
        }

        @Override
        public List<Match> detect(final DocumentText text, final Collection<Match> found) {
            work.accept(text, found);
            return List.copyOf(found);
        }

        @Override
        public List<Match> clean(final List<Match> partial) {
            return distinct ? partial.stream().distinct().toList() : partial;
        }
    }

    private static void sleepForever() {
        try {
            Thread.sleep(60_000);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private static AnalysisService service(final int seconds, final Detector... detectors) {
        final LimitsProperties limits = new LimitsProperties(50, 1_000_000, seconds, 200);
        return new AnalysisService(new ExtractorRegistry(List.of(new PlainTextExtractor())), List.of(detectors),
                new ScoreCalculator(new ScoringProperties(WEIGHTS, 30, 70, 0.10, 10)), limits,
                new LlmDetector(new LlmProperties("", "", "m", 5, 2000)));
    }

    private static FileResult analyze(final AnalysisService service) {
        return service.analyze("note.txt", "Bonjour, ceci est une note.".getBytes(StandardCharsets.UTF_8),
                AnalysisOptions.defaults());
    }

    @Test
    void theDetectorsRunAtTheSameTime() {
        // Each detector waits for the other one: run one after the other, the first would wait for nothing.
        final CyclicBarrier together = new CyclicBarrier(2);
        final BiConsumer<DocumentText, Collection<Match>> meet = (text, found) -> {
            try {
                together.await(10, TimeUnit.SECONDS);
            } catch (InterruptedException | BrokenBarrierException | TimeoutException e) {
                throw new IllegalStateException("the other detector did not start", e);
            }
        };

        final FileResult result = analyze(service(30, Stub.of(DetectorName.rules, meet),
                Stub.of(DetectorName.ner, meet)));

        assertEquals(DetectorState.ok, result.detectors().get(DetectorName.rules));
        assertEquals(DetectorState.ok, result.detectors().get(DetectorName.ner));
        assertTrue(result.complete());
    }

    @Test
    void theTimeLimitIsOneBudgetForTheWholeDocument() {
        final long begin = System.nanoTime();

        final FileResult result = analyze(service(2,
                Stub.of(DetectorName.rules, (text, found) -> sleepForever()),
                Stub.of(DetectorName.ner, (text, found) -> sleepForever())));

        final long seconds = TimeUnit.NANOSECONDS.toSeconds(System.nanoTime() - begin);
        assertEquals(DetectorState.timeout, result.detectors().get(DetectorName.rules));
        assertEquals(DetectorState.timeout, result.detectors().get(DetectorName.ner));
        assertTrue(seconds < 4, "one budget of 2 s for both, not 2 s each: took " + seconds + " s");
        assertFalse(result.complete());
    }

    @Test
    void aTimedOutDetectorKeepsWhatItAlreadyFound() {
        final Stub slowNer = Stub.of(DetectorName.ner, (text, found) -> {
            found.add(new Match(EntityType.PERSON, 1, 0, 7, 0.9));
            sleepForever();
        });

        final FileResult result = analyze(service(1, Stub.of(DetectorName.rules, (text, found) -> { }), slowNer));

        assertEquals(DetectorState.timeout, result.detectors().get(DetectorName.ner));
        assertTrue(result.findings().stream().anyMatch(f -> f.type() == EntityType.PERSON
                && f.detector() == DetectorName.ner), "the partial finding stays: " + result.findings());
        assertNotNull(result.locations());
        assertEquals(1, result.locations().size());
        // The detector did not finish: still no score and no level (decision D1), and the file is not complete.
        assertNull(result.level());
        assertNull(result.score());
        assertFalse(result.complete());
    }

    @Test
    void aFailingDetectorAlsoKeepsWhatItAlreadyFound() {
        final Stub failing = Stub.of(DetectorName.ner, (text, found) -> {
            found.add(new Match(EntityType.PERSON, 1, 0, 7, 0.9));
            throw new DetectorUnavailableException("container error");
        });

        final FileResult result = analyze(service(5, Stub.of(DetectorName.rules, (text, found) -> { }), failing));

        assertEquals(DetectorState.unavailable, result.detectors().get(DetectorName.ner));
        assertTrue(result.findings().stream().anyMatch(f -> f.type() == EntityType.PERSON));
        assertNull(result.level());
    }

    @Test
    void thePartialMatchesAreCleanedByTheDetectorThatGaveThem() {
        final Stub slow = new Stub(DetectorName.ner, (text, found) -> {
            found.add(new Match(EntityType.PERSON, 1, 0, 7, 0.9));
            found.add(new Match(EntityType.PERSON, 1, 0, 7, 0.9));
            sleepForever();
        }, true);

        final FileResult result = analyze(service(1, Stub.of(DetectorName.rules, (text, found) -> { }), slow));

        assertEquals(1, result.locations().size(), "the same match twice is one: " + result.locations());
    }

    @Test
    void aDetectorThatDoesNotHandOverAnythingLeavesNoFindingWhenItTimesOut() {
        final FileResult result = analyze(service(1,
                Stub.of(DetectorName.rules, (text, found) -> sleepForever())));

        assertEquals(DetectorState.timeout, result.detectors().get(DetectorName.rules));
        assertTrue(result.findings().isEmpty());
    }

    /**
     * O7: a huge text used to make the rules themselves time out with nothing to show, and the regular expression
     * could not be interrupted. The rules now work window by window: at the deadline they stop, and the windows
     * already scanned are kept.
     */
    @Test
    void theRulesOnAHugeTextStopAtTheDeadlineAndKeepTheWindowsAlreadyScanned() {
        final Rule slowRule = new Rule() {
            @Override
            public EntityType type() {
                return EntityType.EMAIL;
            }

            @Override
            public List<Match> find(final PageText page) {
                try {
                    Thread.sleep(800);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
                return List.of(new Match(EntityType.EMAIL, page.number(), 0, 3, 1.0));
            }
        };
        final String huge = ("word ".repeat(40) + "\n").repeat(6_500); // about 1.3 million characters
        final long begin = System.nanoTime();

        final FileResult result = service(1, new RulesDetector(List.of(slowRule))).analyze("big.txt",
                huge.getBytes(StandardCharsets.UTF_8), AnalysisOptions.defaults());

        final long millis = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - begin);
        assertEquals(DetectorState.timeout, result.detectors().get(DetectorName.rules));
        assertTrue(millis < 3000, "stopped at the deadline, not after every window: " + millis + " ms");
        assertFalse(result.locations().isEmpty(), "the first window is kept");
        assertTrue(result.locations().size() < 3, "the last window was not scanned: " + result.locations());
        assertFalse(result.complete());
        assertNull(result.level());
    }

    @Test
    void theDurationOfADetectorIsItsOwnNotTheTimeSpentWaitingForTheOthers() {
        final FileResult result = analyze(service(30,
                Stub.of(DetectorName.rules, (text, found) -> { }),
                Stub.of(DetectorName.ner, (text, found) -> {
                    try {
                        Thread.sleep(1500);
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                    }
                })));

        assertTrue(result.timings().rulesMs() < 1000, "the rules were fast: " + result.timings().rulesMs());
        assertTrue(result.timings().nerMs() >= 1400, "the NER took 1.5 s: " + result.timings().nerMs());
    }
}
