package com.linagora.sensitivedata.api;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest
@AutoConfigureMockMvc
class OpenApiConformanceTest {

    @Autowired
    private MockMvc mockMvc;

    @Test
    void publishedDocumentExposesTheFourEndpoints() throws Exception {
        mockMvc.perform(get("/v3/api-docs"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.paths['/v1/analyze'].post").exists())
                .andExpect(jsonPath("$.paths['/v1/redact'].post").exists())
                .andExpect(jsonPath("$.paths['/v1/health'].get").exists())
                .andExpect(jsonPath("$.paths['/v1/categories'].get").exists());
    }

    @Test
    void theDocumentIsPresentedForAReader() throws Exception {
        mockMvc.perform(get("/v3/api-docs"))
                .andExpect(jsonPath("$.info.title").value("Sensitive data detection service"))
                .andExpect(jsonPath("$.info.description").isNotEmpty())
                .andExpect(jsonPath("$.info.license.name").value("AGPL-3.0-or-later"))
                .andExpect(jsonPath("$.paths['/v1/analyze'].post.summary").isNotEmpty())
                .andExpect(jsonPath("$.paths['/v1/analyze'].post.description").isNotEmpty())
                .andExpect(jsonPath("$.paths['/v1/redact'].post.summary").isNotEmpty())
                .andExpect(jsonPath("$.paths['/v1/health'].get.summary").isNotEmpty())
                .andExpect(jsonPath("$.paths['/v1/categories'].get.summary").isNotEmpty());
    }

    @Test
    void everyParameterIsDescribed() throws Exception {
        mockMvc.perform(get("/v3/api-docs"))
                .andExpect(jsonPath("$.paths['/v1/analyze'].post.parameters[?(@.description == null || @.description == '')]")
                        .isEmpty())
                .andExpect(jsonPath("$.paths['/v1/redact'].post.parameters[?(@.description == null || @.description == '')]")
                        .isEmpty());
    }

    @Test
    void theErrorsOfTheRedactionAreDocumented() throws Exception {
        mockMvc.perform(get("/v3/api-docs"))
                .andExpect(jsonPath("$.paths['/v1/redact'].post.responses['200']").exists())
                .andExpect(jsonPath("$.paths['/v1/redact'].post.responses['400']").exists())
                .andExpect(jsonPath("$.paths['/v1/redact'].post.responses['413']").exists())
                .andExpect(jsonPath("$.paths['/v1/redact'].post.responses['415']").exists())
                .andExpect(jsonPath("$.paths['/v1/redact'].post.responses['422']").exists());
    }

    @Test
    void redactWithoutFileGives400() throws Exception {
        mockMvc.perform(multipart("/v1/redact"))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith("application/problem+json"));
    }
}
