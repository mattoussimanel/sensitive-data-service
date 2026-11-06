package com.linagora.sensitivedata.api;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.test.web.servlet.MockMvc;

@WebMvcTest(value = HealthController.class, properties = { "llm.base-url=http://gateway.example/v1",
        "llm.api-key=not-a-real-key", "ner.base-url=http://ner.example:8000" })
class HealthControllerAllConfiguredTest {

    @Autowired
    private MockMvc mockMvc;

    @Test
    void statusIsUpWhenEveryDetectorIsConfigured() throws Exception {
        mockMvc.perform(get("/v1/health"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UP"))
                .andExpect(jsonPath("$.detectors.rules").value("ok"))
                .andExpect(jsonPath("$.detectors.ner").value("ok"))
                .andExpect(jsonPath("$.detectors.llm").value("ok"));
    }
}
