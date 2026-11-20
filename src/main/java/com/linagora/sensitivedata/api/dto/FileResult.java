package com.linagora.sensitivedata.api.dto;

import java.util.List;
import java.util.Map;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.linagora.sensitivedata.domain.Category;
import com.linagora.sensitivedata.domain.DetectorName;
import com.linagora.sensitivedata.domain.Level;

/**
 * Result for one file, as in the OpenAPI {@code FileResult}. {@code score} and {@code level}
 * are null when no reliable level exists (skipped, error, a requested rules or NER detector that did not
 * run to the end, a truncated text without finding): a document that was not analysed is never LOW.
 * {@code complete} is true when every requested detector ran to the end. An LLM that failed does not
 * remove the level (it only raises it) but makes {@code complete} false; an LLM that is not configured
 * does not count.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record FileResult(
        String filename,
        Status status,
        String reason,
        Integer score,
        Level level,
        List<Category> categories,
        String summary,
        List<FindingDto> findings,
        List<LocationDto> locations,
        Map<DetectorName, DetectorState> detectors,
        @JsonProperty("detectors_not_run") List<DetectorName> detectorsNotRun,
        Boolean truncated,
        Boolean complete,
        Timings timings) {

    public enum Status { analyzed, skipped, error }

    public enum DetectorState { ok, unavailable, timeout, skipped }

    public record Timings(
            @JsonProperty("total_ms") Long totalMs,
            @JsonProperty("rules_ms") Long rulesMs,
            @JsonProperty("ner_ms") Long nerMs,
            @JsonProperty("llm_ms") Long llmMs) {
    }

    public static FileResult skipped(final String filename, final String reason) {
        return new FileResult(filename, Status.skipped, reason, null, null, null, null, null, null,
                null, null, null, null, null);
    }

    public static FileResult error(final String filename, final String reason) {
        return new FileResult(filename, Status.error, reason, null, null, null, null, null, null,
                null, null, null, null, null);
    }
}
