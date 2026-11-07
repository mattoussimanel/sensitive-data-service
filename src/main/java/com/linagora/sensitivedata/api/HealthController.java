package com.linagora.sensitivedata.api;

import java.util.LinkedHashMap;
import java.util.Map;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import com.linagora.sensitivedata.config.LimitsProperties;
import com.linagora.sensitivedata.config.LlmProperties;
import com.linagora.sensitivedata.config.NerProperties;

@RestController
@Tag(name = "service")
public class HealthController {

    private final LimitsProperties limits;
    private final LlmProperties llm;
    private final NerProperties ner;
    private final String serviceVersion;

    public HealthController(final LimitsProperties limits, final LlmProperties llm, final NerProperties ner,
            @Value("${app.version}") final String serviceVersion) {
        this.limits = limits;
        this.llm = llm;
        this.ner = ner;
        this.serviceVersion = serviceVersion;
    }

    @GetMapping("/v1/health")
    @Operation(summary = "State of the service and of its detectors",
            description = "UP when the rules, the NER and the LLM are all configured, DEGRADED otherwise. "
                    + "`ok` means configured, not reachable: no call is made at each health check. "
                    + "Also returns the limits in force.")
    public Map<String, Object> health() {
        final Map<String, Object> body = new LinkedHashMap<>();
        // "ok" means configured (address, and key for the LLM); no call is made on every health check.
        // UP only when every detector is configured, DEGRADED otherwise.
        body.put("status", llm.isConfigured() && ner.isConfigured() ? "UP" : "DEGRADED");

        final Map<String, String> detectors = new LinkedHashMap<>();
        detectors.put("rules", "ok");
        detectors.put("ner", ner.isConfigured() ? "ok" : "unavailable");
        detectors.put("llm", llm.isConfigured() ? "ok" : "unavailable");
        body.put("detectors", detectors);

        final Map<String, Integer> limitsBody = new LinkedHashMap<>();
        limitsBody.put("max_file_mb", limits.maxFileMb());
        limitsBody.put("max_text_chars", limits.maxTextChars());
        limitsBody.put("max_document_seconds", limits.maxDocumentSeconds());
        body.put("limits", limitsBody);

        body.put("service_version", serviceVersion);
        return body;
    }
}
