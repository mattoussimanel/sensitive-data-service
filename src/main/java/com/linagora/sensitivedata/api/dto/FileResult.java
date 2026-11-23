package com.linagora.sensitivedata.api.dto;

import java.util.List;
import java.util.Map;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.linagora.sensitivedata.domain.Category;
import com.linagora.sensitivedata.domain.Decision;
import com.linagora.sensitivedata.domain.DetectorName;
import com.linagora.sensitivedata.domain.Level;
import com.linagora.sensitivedata.domain.ReasonCode;

/**
 * Result for one file, as in the OpenAPI {@code FileResult}. {@code score} and {@code level}
 * are null when no reliable level exists (skipped, error, a requested rules or NER detector that did not
 * run to the end, a truncated text without finding): a document that was not analysed is never LOW.
 * {@code complete} is true when every requested detector ran to the end. An LLM that failed does not
 * remove the level (it only raises it) but makes {@code complete} false; an LLM that is not configured
 * does not count. {@code reasonCode} is the stable code of {@code reason} (skipped or error);
 * {@code documentId} is the identifier the caller gave for this file, echoed unchanged.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record FileResult(
        String filename,
        @JsonProperty("document_id") String documentId,
        Status status,
        String reason,
        @JsonProperty("reason_code") ReasonCode reasonCode,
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
        Decision decision,
        @JsonProperty("decision_reasons") List<String> decisionReasons,
        Timings timings) {

    public enum Status { analyzed, skipped, error }

    public enum DetectorState { ok, unavailable, timeout, skipped }

    public record Timings(
            @JsonProperty("total_ms") Long totalMs,
            @JsonProperty("rules_ms") Long rulesMs,
            @JsonProperty("ner_ms") Long nerMs,
            @JsonProperty("llm_ms") Long llmMs) {
    }

    public static FileResult skipped(final String filename, final ReasonCode code) {
        return refused(filename, Status.skipped, code);
    }

    public static FileResult error(final String filename, final ReasonCode code) {
        return refused(filename, Status.error, code);
    }

    private static FileResult refused(final String filename, final Status status, final ReasonCode code) {
        return new FileResult(filename, null, status, code.text(), code, null, null, null, null, null, null,
                null, null, null, null, null, null, null);
    }

    /** The same result with the identifier the caller gave for this file. */
    public FileResult withDocumentId(final String id) {
        return new FileResult(filename, id, status, reason, reasonCode, score, level, categories, summary, findings,
                locations, detectors, detectorsNotRun, truncated, complete, decision, decisionReasons, timings);
    }

    /** The same result with what the service recommends for the client that asked (null: no decision). */
    public FileResult withDecision(final Decision recommended, final List<String> why) {
        return new FileResult(filename, documentId, status, reason, reasonCode, score, level, categories, summary,
                findings, locations, detectors, detectorsNotRun, truncated, complete, recommended, why, timings);
    }
}
