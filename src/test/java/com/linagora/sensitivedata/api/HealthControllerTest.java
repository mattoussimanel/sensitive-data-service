package com.linagora.sensitivedata.api;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.test.web.servlet.MockMvc;

@WebMvcTest(HealthController.class)
class HealthControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @Test
    void healthReportsRulesOkAndOthersUnavailable() throws Exception {
        mockMvc.perform(get("/v1/health"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("DEGRADED"))
                .andExpect(jsonPath("$.detectors.rules").value("ok"))
                .andExpect(jsonPath("$.detectors.ner").value("unavailable"))
                .andExpect(jsonPath("$.detectors.llm").value("unavailable"))
                .andExpect(jsonPath("$.limits.max_file_mb").value(50))
                .andExpect(jsonPath("$.limits.max_text_chars").value(1000000))
                .andExpect(jsonPath("$.limits.max_document_seconds").value(60))
                .andExpect(jsonPath("$.service_version").isNotEmpty());
    }
}
