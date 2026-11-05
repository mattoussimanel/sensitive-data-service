package com.linagora.sensitivedata.analysis;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import com.linagora.sensitivedata.api.dto.FileResult;
import com.linagora.sensitivedata.api.dto.FileResult.DetectorState;
import com.linagora.sensitivedata.api.dto.FindingDto;
import com.linagora.sensitivedata.api.dto.LocationDto;
import com.linagora.sensitivedata.config.LimitsProperties;
import com.linagora.sensitivedata.detection.Detector;
import com.linagora.sensitivedata.domain.Category;
import com.linagora.sensitivedata.domain.DetectorName;
import com.linagora.sensitivedata.domain.DocumentText;
import com.linagora.sensitivedata.domain.EntityType;
import com.linagora.sensitivedata.domain.Match;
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
 */
@Service
public class AnalysisService {

    private static final Logger LOG = LoggerFactory.getLogger(AnalysisService.class);

    private static final String SUMMARY = "Rules-only analysis";

    private final ExtractorRegistry registry;
    private final Map<DetectorName, Detector> detectors = new EnumMap<>(DetectorName.class);
    private final ScoreCalculator calculator;
    private final LimitsProperties limits;
    private final ExecutorService executor = Executors.newCachedThreadPool(runnable -> {
        final Thread thread = new Thread(runnable, "detector");
        thread.setDaemon(true);
        return thread;
    });

    public AnalysisService(final ExtractorRegistry registry, final List<Detector> detectors,
            final ScoreCalculator calculator, final LimitsProperties limits) {
        this.registry = registry;
        detectors.forEach(detector -> this.detectors.put(detector.name(), detector));
        this.calculator = calculator;
        this.limits = limits;
    }

    @PreDestroy
    void shutdown() {
        executor.shutdownNow();
    }

    public FileResult analyze(final String filename, final byte[] content, final AnalysisOptions options) {
        final String name = filename == null ? "" : filename;
        try {
            return doAnalyze(name, content, options);
        } catch (RuntimeException e) {
            // Only the exception class: its message could contain document content.
            LOG.warn("Analysis failed: {}", e.getClass().getSimpleName());
            return FileResult.error(name, "internal error");
        }
    }

    private FileResult doAnalyze(final String name, final byte[] content, final AnalysisOptions options) {
        final long start = System.nanoTime();
        if (content == null || content.length == 0) {
            return FileResult.skipped(name, "empty file");
        }
        if (content.length > limits.maxFileMb() * 1024L * 1024L) {
            return FileResult.skipped(name, "file too large");
        }
        final Optional<TextExtractor> extractor = registry.find(name);
        if (extractor.isEmpty()) {
            return FileResult.skipped(name, "unsupported format");
        }
        final DocumentText text;
        try {
            text = extractor.get().extract(content);
        } catch (UnreadableDocumentException e) {
            return FileResult.skipped(name, e.getMessage());
        }
        if (text.pages().stream().map(PageText::text).allMatch(Texts::isBlank)) {
            return FileResult.skipped(name, "no readable text");
        }

        final boolean truncated = text.totalChars() > limits.maxTextChars();
        final Map<DetectorName, DetectorState> states = new EnumMap<>(DetectorName.class);
        final Map<DetectorName, List<Match>> found = new EnumMap<>(DetectorName.class);
        final Map<DetectorName, Long> durations = new EnumMap<>(DetectorName.class);
        for (final DetectorName detectorName : DetectorName.values()) {
            final Detector detector = detectors.get(detectorName);
            // Over the text limit, only the (cheap) rules run.
            final boolean wanted = options.detectors().contains(detectorName)
                    && detector != null
                    && (!truncated || detectorName == DetectorName.rules);
            if (!wanted) {
                states.put(detectorName, DetectorState.skipped);
                continue;
            }
            run(detector, text, states, found, durations);
        }
        if (states.values().stream().allMatch(state -> state == DetectorState.skipped)) {
            return FileResult.skipped(name, "no requested detector available");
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

        final boolean anyOk = states.containsValue(DetectorState.ok);
        // No reliable level when nothing ran to the end, or when a truncated text had no finding.
        final boolean reliable = anyOk && !(truncated && all.isEmpty());
        final ScoreResult score = reliable ? calculator.compute(all, Optional.empty()) : null;

        final List<FindingDto> findings = findings(kept);
        final EnumSet<Category> categories = EnumSet.noneOf(Category.class);
        findings.forEach(finding -> categories.add(finding.category()));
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

        return new FileResult(name, FileResult.Status.analyzed, null,
                score == null ? null : score.score(), score == null ? null : score.level(),
                List.copyOf(categories), SUMMARY, findings, locations, states, notRun, truncated, timings);
    }

    private void run(final Detector detector, final DocumentText text,
            final Map<DetectorName, DetectorState> states, final Map<DetectorName, List<Match>> found,
            final Map<DetectorName, Long> durations) {
        final DetectorName detectorName = detector.name();
        final long begin = System.nanoTime();
        final Future<List<Match>> future = executor.submit(() -> detector.detect(text));
        try {
            found.put(detectorName, future.get(limits.maxDocumentSeconds(), TimeUnit.SECONDS));
            states.put(detectorName, DetectorState.ok);
        } catch (TimeoutException e) {
            future.cancel(true);
            states.put(detectorName, DetectorState.timeout);
        } catch (ExecutionException e) {
            LOG.warn("Detector {} failed: {}", detectorName, e.getCause().getClass().getSimpleName());
            states.put(detectorName, DetectorState.unavailable);
        } catch (InterruptedException e) {
            future.cancel(true);
            Thread.currentThread().interrupt();
            states.put(detectorName, DetectorState.unavailable);
        }
        durations.put(detectorName, (System.nanoTime() - begin) / 1_000_000);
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
