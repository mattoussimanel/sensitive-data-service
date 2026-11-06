package com.linagora.sensitivedata.api;

import java.util.LinkedHashMap;
import java.util.Map;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import com.linagora.sensitivedata.config.LimitsProperties;
import com.linagora.sensitivedata.config.LlmProperties;

@RestController
public class HealthController {

    private final LimitsProperties limits;
    private final LlmProperties llm;
    private final String serviceVersion;

    public HealthController(final LimitsProperties limits, final LlmProperties llm,
            @Value("${app.version}") final String serviceVersion) {
        this.limits = limits;
        this.llm = llm;
        this.serviceVersion = serviceVersion;
    }

    @GetMapping("/v1/health")
    public Map<String, Object> health() {
        final Map<String, Object> body = new LinkedHashMap<>();
        // DEGRADED: the NER detector does not exist yet.
        body.put("status", "DEGRADED");

        final Map<String, String> detectors = new LinkedHashMap<>();
        detectors.put("rules", "ok");
        detectors.put("ner", "unavailable");
        // "ok" means configured (address and key set); a call is not made on every health check.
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
