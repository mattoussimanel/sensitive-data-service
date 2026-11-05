package com.linagora.sensitivedata.api.dto;

import java.util.List;

import com.fasterxml.jackson.annotation.JsonProperty;

public record AnalyzeResponse(
        @JsonProperty("request_id") String requestId,
        @JsonProperty("schema_version") String schemaVersion,
        List<FileResult> results) {
}
