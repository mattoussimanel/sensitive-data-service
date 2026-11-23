package com.linagora.sensitivedata.analysis;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicLong;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import com.linagora.sensitivedata.api.dto.FileResult;
import com.linagora.sensitivedata.api.dto.FileResult.DetectorState;
import com.linagora.sensitivedata.api.dto.FindingDto;
import com.linagora.sensitivedata.api.dto.LocationDto;
import com.linagora.sensitivedata.config.LimitsProperties;
import com.linagora.sensitivedata.detection.Detector;
import com.linagora.sensitivedata.detection.DetectorUnavailableException;
import com.linagora.sensitivedata.detection.llm.LlmAssessment;
import com.linagora.sensitivedata.detection.llm.LlmDetector;
import com.linagora.sensitivedata.detection.llm.LlmUnavailableException;
import com.linagora.sensitivedata.domain.Category;
import com.linagora.sensitivedata.domain.DetectorName;
import com.linagora.sensitivedata.domain.DocumentText;
import com.linagora.sensitivedata.domain.EntityType;
import com.linagora.sensitivedata.domain.Level;
import com.linagora.sensitivedata.domain.AreaMatch;
import com.linagora.sensitivedata.domain.Match;
import com.linagora.sensitivedata.domain.ReasonCode;
import com.linagora.sensitivedata.domain.PageText;
import com.linagora.sensitivedata.extraction.ExtractorRegistry;
import com.linagora.sensitivedata.extraction.TextExtractor;
import com.linagora.sensitivedata.extraction.Texts;
import com.linagora.sensitivedata.extraction.UnreadableDocumentException;
import com.linagora.sensitivedata.scoring.ScoreCalculator;
import com.linagora.sensitivedata.scoring.ScoreResult;

import jakarta.annotation.PreDestroy;

/**
 * Pipeline for one file: input checks, text extraction, detectors (with a time limit), score.
 * It never throws for a bad input and never logs or returns document content.
 *
 * <p>The rules (and later the NER) give positions. The LLM gives only a global level, used as a
 * floor: it can raise the level, never lower it.
 */
@Service
public class AnalysisService {

    private static final Logger LOG = LoggerFactory.getLogger(AnalysisService.class);

    private static final String RULES_ONLY_SUMMARY = "Rules-only analysis";

    private final ExtractorRegistry registry;
    private final Map<DetectorName, Detector> detectors = new EnumMap<>(DetectorName.class);
    private final ScoreCalculator calculator;
    private final LimitsProperties limits;
    private final LlmDetector llm;
    private final ExecutorService executor = Executors.newCachedThreadPool(runnable -> {
        final Thread thread = new Thread(runnable, "detector");
        thread.setDaemon(true);
        return thread;
    });

    public AnalysisService(final ExtractorRegistry registry, final List<Detector> detectors,
            final ScoreCalculator calculator, final LimitsProperties limits, final LlmDetector llm) {
        this.registry = registry;
        detectors.forEach(detector -> this.detectors.put(detector.name(), detector));
        this.calculator = calculator;
        this.limits = limits;
        this.llm = llm;
    }

    @PreDestroy
    void shutdown() {
        executor.shutdownNow();
    }

    /**
     * The result for one file and what it was built from (positions and areas only), for redaction.
     */
    public record Outcome(FileResult result, List<Match> matches, List<AreaMatch> areas) {

        public Outcome(final FileResult result, final List<Match> matches) {
            this(result, matches, List.of());
        }
    }

    public FileResult analyze(final String filename, final byte[] content, final AnalysisOptions options) {
        return analyzeWithMatches(filename, content, options).result();
    }

    public Outcome analyzeWithMatches(final String filename, final byte[] content, final AnalysisOptions options) {
        final String name = filename == null ? "" : filename;
        final List<Match> matches = new ArrayList<>();
        final List<AreaMatch> areas = new ArrayList<>();
        try {
            final FileResult result = doAnalyze(name, content, options, matches, areas);
            return new Outcome(result, List.copyOf(matches), List.copyOf(areas));
        } catch (RuntimeException e) {
            // Only the exception class: its message could contain document content.
            LOG.warn("Analysis failed: {}", e.getClass().getSimpleName());
            return new Outcome(FileResult.error(name, ReasonCode.INTERNAL_ERROR), List.of());
        }
    }

    private FileResult doAnalyze(final String name, final byte[] content, final AnalysisOptions options,
            final List<Match> sink, final List<AreaMatch> areaSink) {
        final long start = System.nanoTime();
        if (content == null || content.length == 0) {
            return FileResult.skipped(name, ReasonCode.EMPTY_FILE);
        }
        if (content.length > limits.maxFileMb() * 1024L * 1024L) {
            return FileResult.skipped(name, ReasonCode.FILE_TOO_LARGE);
        }
        final Optional<TextExtractor> extractor = registry.find(name);
        if (extractor.isEmpty()) {
            return FileResult.skipped(name, ReasonCode.UNSUPPORTED_FORMAT);
        }
        final DocumentText text;
        try {
            text = extractor.get().extract(content);
        } catch (UnreadableDocumentException e) {
            return FileResult.skipped(name, e.code());
        }
        if (text.pages().stream().map(PageText::text).allMatch(Texts::isBlank)) {
            return FileResult.skipped(name, ReasonCode.NO_READABLE_TEXT);
        }

        final boolean truncated = text.totalChars() > limits.maxTextChars();
        if (options.detectors().stream().noneMatch(this::isAvailable)) {
            return FileResult.skipped(name, ReasonCode.NO_DETECTOR_AVAILABLE);
        }
        final Map<DetectorName, DetectorState> states = new EnumMap<>(DetectorName.class);
        final Map<DetectorName, List<Match>> found = new EnumMap<>(DetectorName.class);
        final Map<DetectorName, Long> durations = new EnumMap<>(DetectorName.class);
        // Every detector that has to run is started now and they run at the same time, under ONE time budget
        // for the document (design 4, step 4; specification 5: 60 s per document, not per detector).
        final long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(limits.maxDocumentSeconds());
        final Map<DetectorName, Run<List<Match>>> runs = new EnumMap<>(DetectorName.class);
        Run<LlmAssessment> llmRun = null;
        for (final DetectorName detectorName : DetectorName.values()) {
            if (detectorName == DetectorName.llm) {
                // A truncated text is analysed by the rules only (specification 5, design 4.3).
                llmRun = startLlm(text, options, truncated, states);
                continue;
            }
            final Detector detector = detectors.get(detectorName);
            // Over the text limit, only the (cheap) rules run.
            final boolean wanted = options.detectors().contains(detectorName)
                    && detector != null
                    && (!truncated || detectorName == DetectorName.rules);
            if (wanted && !detector.isAvailable()) {
                // Requested, but it cannot run (for example its service address is not set).
                states.put(detectorName, DetectorState.unavailable);
                continue;
            }
            if (!wanted) {
                states.put(detectorName, DetectorState.skipped);
                continue;
            }
            runs.put(detectorName, new Run<>(executor, partial -> detector.detect(text, partial)));
        }
        runs.forEach((detectorName, run) -> collect(detectorName, run, deadline, states, found, durations));
        final Optional<LlmAssessment> assessment = collectLlm(llmRun, deadline, states, durations);
        if (states.values().stream().allMatch(state -> state == DetectorState.skipped)) {
            return FileResult.skipped(name, ReasonCode.NO_DETECTOR_AVAILABLE);
        }

        final List<Match> all = new ArrayList<>();
        final Map<DetectorName, List<Match>> kept = new EnumMap<>(DetectorName.class);
        found.forEach((detectorName, matches) -> {
            final List<Match> filtered = matches.stream()
                    .filter(match -> options.categories().isEmpty()
                            || options.categories().contains(match.type().category()))
                    .toList();
            kept.put(detectorName, filtered);
            all.addAll(filtered);
        });
        all.sort(Comparator.comparingInt(Match::page).thenComparingInt(Match::start));
        sink.addAll(all);

        // The areas the extractor found (signed signature fields) belong to the rules: they are
        // reported only if the rules were asked for and ran to the end.
        final List<AreaMatch> areas = states.get(DetectorName.rules) == DetectorState.ok
                ? text.areas().stream()
                        .filter(area -> options.categories().isEmpty()
                                || options.categories().contains(area.type().category()))
                        .toList()
                : List.of();
        areaSink.addAll(areas);

        // The LLM floor counts only if it concerns a requested category (like the findings do).
        final Optional<Level> floor = assessment
                .filter(answer -> concerns(answer, options.categories()))
                .map(LlmAssessment::level);
        final boolean anyOk = states.containsValue(DetectorState.ok);
        // A requested rules or NER detector that did not run to the end leaves no level: what it would have
        // found is missing, so a low score could be a lack of data (specification 3.5 and 6.2). A truncated
        // text without any finding has none either: "LOW" cannot vouch for the part nobody analysed.
        final boolean coreFinished = !unfinished(DetectorName.rules, options, states)
                && !unfinished(DetectorName.ner, options, states);
        final boolean reliable = anyOk && coreFinished && !(truncated && all.isEmpty() && areas.isEmpty());
        // The LLM only raises a level, so its failure keeps the level, but the file is then not complete.
        final boolean complete = coreFinished && !unfinished(DetectorName.llm, options, states);
        final ScoreResult score = reliable ? calculator.compute(all, areas, floor) : null;

        final List<FindingDto> findings = findings(kept);
        findings.addAll(areaFindings(areas));
        final EnumSet<Category> categories = EnumSet.noneOf(Category.class);
        findings.forEach(finding -> categories.add(finding.category()));
        assessment.ifPresent(answer -> answer.categories().stream()
                .filter(category -> options.categories().isEmpty() || options.categories().contains(category))
                .forEach(categories::add));
        final List<DetectorName> notRun = new ArrayList<>();
        states.forEach((detectorName, state) -> {
            if (state == DetectorState.skipped) {
                notRun.add(detectorName);
            }
        });
        final List<LocationDto> locations = options.includeLocations()
                ? all.stream().map(m -> new LocationDto(m.type(), m.page(), m.start(), m.end(),
                        m.confidence())).toList()
                : null;
        final FileResult.Timings timings = new FileResult.Timings(
                (System.nanoTime() - start) / 1_000_000, durations.get(DetectorName.rules),
                durations.get(DetectorName.ner), durations.get(DetectorName.llm));

        return new FileResult(name, null, FileResult.Status.analyzed, null, null,
                score == null ? null : score.score(), score == null ? null : score.level(),
                List.copyOf(categories), summary(states), findings, locations, states, notRun, truncated, complete,
                null, null, timings);
    }

    /**
     * True when the caller asked for this detector, the service has it, and it did not run to the end. A
     * detector the service does not have cannot be asked for. An LLM that is not configured does not count: a
     * missing gateway is a deployment choice (specification 6.1, "score without LLM"), not a failure.
     */
    private boolean unfinished(final DetectorName detectorName, final AnalysisOptions options,
            final Map<DetectorName, DetectorState> states) {
        if (!options.detectors().contains(detectorName)) {
            return false;
        }
        if (detectorName == DetectorName.llm ? !llm.isConfigured() : !detectors.containsKey(detectorName)) {
            return false;
        }
        return states.get(detectorName) != DetectorState.ok;
    }

    /** A detector can run if it exists, and for the LLM if its address and key are set. */
    private boolean isAvailable(final DetectorName detectorName) {
        if (detectorName == DetectorName.llm) {
            return llm.isConfigured();
        }
        final Detector detector = detectors.get(detectorName);
        return detector != null && detector.isAvailable();
    }

    /** Names the detectors that ran to the end, for example "Rules and NER analysis". */
    private static String summary(final Map<DetectorName, DetectorState> states) {
        final List<String> used = new ArrayList<>();
        if (states.get(DetectorName.rules) == DetectorState.ok) {
            used.add("Rules");
        }
        if (states.get(DetectorName.ner) == DetectorState.ok) {
            used.add("NER");
        }
        if (states.get(DetectorName.llm) == DetectorState.ok) {
            used.add("LLM");
        }
        return switch (used.size()) {
            case 0 -> RULES_ONLY_SUMMARY;
            case 1 -> "Rules".equals(used.get(0)) ? RULES_ONLY_SUMMARY : used.get(0) + "-only analysis";
            case 2 -> used.get(0) + " and " + used.get(1) + " analysis";
            default -> used.get(0) + ", " + used.get(1) + " and " + used.get(2) + " analysis";
        };
    }

    private static boolean concerns(final LlmAssessment answer, final Set<Category> requested) {
        return requested.isEmpty() || answer.categories().stream().anyMatch(requested::contains);
    }

    /** Starts the LLM, or says why it does not run; null when it does not. */
    private Run<LlmAssessment> startLlm(final DocumentText text, final AnalysisOptions options,
            final boolean truncated, final Map<DetectorName, DetectorState> states) {
        if (!options.detectors().contains(DetectorName.llm)) {
            states.put(DetectorName.llm, DetectorState.skipped);
            return null;
        }
        if (!llm.isConfigured()) {
            states.put(DetectorName.llm, DetectorState.unavailable);
            return null;
        }
        if (truncated) {
            // Configured and asked for, but not run: the specification analyses a truncated text with the rules only.
            states.put(DetectorName.llm, DetectorState.skipped);
            return null;
        }
        return new Run<>(executor, partial -> llm.assess(text));
    }

    /** The time left before the end of the budget of the document; zero when it is over. */
    private static long remainingNanos(final long deadline) {
        return Math.max(0, deadline - System.nanoTime());
    }

    private Optional<LlmAssessment> collectLlm(final Run<LlmAssessment> run, final long deadline,
            final Map<DetectorName, DetectorState> states, final Map<DetectorName, Long> durations) {
        if (run == null) {
            return Optional.empty();
        }
        final Future<LlmAssessment> future = run.future;
        Optional<LlmAssessment> result = Optional.empty();
        try {
            result = Optional.of(future.get(remainingNanos(deadline), TimeUnit.NANOSECONDS));
            states.put(DetectorName.llm, DetectorState.ok);
        } catch (TimeoutException e) {
            future.cancel(true);
            states.put(DetectorName.llm, DetectorState.timeout);
        } catch (ExecutionException e) {
            // LlmDetector already logged the kind of failure; only an unexpected one is logged here.
            final boolean timedOut = e.getCause() instanceof LlmUnavailableException unavailable
                    && unavailable.isTimeout();
            if (!(e.getCause() instanceof LlmUnavailableException)) {
                LOG.warn("LLM failed: {}", e.getCause().getClass().getSimpleName());
            }
            states.put(DetectorName.llm, timedOut ? DetectorState.timeout : DetectorState.unavailable);
        } catch (InterruptedException e) {
            future.cancel(true);
            Thread.currentThread().interrupt();
            states.put(DetectorName.llm, DetectorState.unavailable);
        }
        durations.put(DetectorName.llm, run.elapsedMillis());
        return result;
    }

    /**
     * Waits for one detector until the end of the budget of the document. If it times out or fails, what it
     * had already found is kept (cleaned by the detector), with the state that says it did not finish.
     */
    private void collect(final DetectorName detectorName, final Run<List<Match>> run, final long deadline,
            final Map<DetectorName, DetectorState> states, final Map<DetectorName, List<Match>> found,
            final Map<DetectorName, Long> durations) {
        final Future<List<Match>> future = run.future;
        try {
            found.put(detectorName, future.get(remainingNanos(deadline), TimeUnit.NANOSECONDS));
            states.put(detectorName, DetectorState.ok);
        } catch (TimeoutException e) {
            future.cancel(true);
            states.put(detectorName, DetectorState.timeout);
            keepPartial(detectorName, run, found);
        } catch (ExecutionException e) {
            keepPartial(detectorName, run, found);
            if (e.getCause() instanceof DetectorUnavailableException unavailable) {
                // The detector already logged the kind of failure.
                states.put(detectorName, unavailable.isTimeout() ? DetectorState.timeout : DetectorState.unavailable);
            } else {
                LOG.warn("Detector {} failed: {}", detectorName, e.getCause().getClass().getSimpleName());
                states.put(detectorName, DetectorState.unavailable);
            }
        } catch (InterruptedException e) {
            future.cancel(true);
            Thread.currentThread().interrupt();
            states.put(detectorName, DetectorState.unavailable);
        }
        durations.put(detectorName, run.elapsedMillis());
    }

    /** Keeps the matches a detector handed over before it timed out or failed (specification 5). */
    private void keepPartial(final DetectorName detectorName, final Run<List<Match>> run,
            final Map<DetectorName, List<Match>> found) {
        if (!run.partial.isEmpty()) {
            found.put(detectorName, detectors.get(detectorName).clean(List.copyOf(run.partial)));
        }
    }

    /** Work started on the executor: its future, its own duration, and the matches it has handed over so far. */
    private static final class Run<T> {

        /** The work, which may hand over matches into the collection before it ends. */
        @FunctionalInterface
        interface Work<T> {
            T run(Collection<Match> partial) throws Exception;
        }

        final Future<T> future;
        final List<Match> partial = new CopyOnWriteArrayList<>();
        private final long startedAt = System.nanoTime();
        private final AtomicLong endedAt = new AtomicLong();

        Run(final ExecutorService executor, final Work<T> work) {
            this.future = executor.submit(() -> {
                try {
                    return work.run(partial);
                } finally {
                    endedAt.set(System.nanoTime());
                }
            });
        }

        /** Its own duration: until it ended, or until now when it has not (a timeout). */
        long elapsedMillis() {
            final long end = endedAt.get();
            return ((end == 0 ? System.nanoTime() : end) - startedAt) / 1_000_000;
        }
    }

    /** One finding per area type, attributed to the rules; the areas have no text location. */
    private static List<FindingDto> areaFindings(final List<AreaMatch> areas) {
        final Map<EntityType, Integer> counts = new EnumMap<>(EntityType.class);
        areas.forEach(area -> counts.merge(area.type(), 1, Integer::sum));
        final List<FindingDto> findings = new ArrayList<>();
        counts.forEach((type, count) ->
                findings.add(new FindingDto(type, type.category(), count, DetectorName.rules)));
        return findings;
    }

    private static List<FindingDto> findings(final Map<DetectorName, List<Match>> byDetector) {
        final List<FindingDto> findings = new ArrayList<>();
        byDetector.forEach((detectorName, matches) -> {
            final Map<EntityType, Integer> counts = new EnumMap<>(EntityType.class);
            matches.forEach(match -> counts.merge(match.type(), 1, Integer::sum));
            counts.forEach((type, count) ->
                    findings.add(new FindingDto(type, type.category(), count, detectorName)));
        });
        return findings;
    }
}
