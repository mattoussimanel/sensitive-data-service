package com.linagora.sensitivedata.api;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;

/** When an API key is configured, the two document routes require it; the rest stays open. */
@SpringBootTest(properties = "security.api-key=test-key-123")
@AutoConfigureMockMvc
class ApiKeyTest {

    private static final MockMultipartFile TEXT = new MockMultipartFile("files", "a.txt", "text/plain",
            "hello".getBytes());
    private static final MockMultipartFile PDF = new MockMultipartFile("file", "a.pdf", "application/pdf",
            "x".getBytes());

    @Autowired
    private MockMvc mockMvc;

    @Test
    void withoutTheKeyTheAnalysisIsRefusedWith401() throws Exception {
        mockMvc.perform(multipart("/v1/analyze").file(TEXT))
                .andExpect(status().isUnauthorized())
                .andExpect(content().contentTypeCompatibleWith("application/problem+json"))
                .andExpect(jsonPath("$.status").value(401));
    }

    @Test
    void withAWrongKeyTheRedactionIsRefusedWith401AndTheKeyIsNeverEchoed() throws Exception {
        final String body = mockMvc.perform(multipart("/v1/redact").file(PDF).header("X-API-Key", "wrong-key"))
                .andExpect(status().isUnauthorized())
                .andReturn().getResponse().getContentAsString();

        assertFalse(body.contains("wrong-key") || body.contains("test-key-123"));
    }

    @Test
    void withTheRightKeyTheAnalysisWorks() throws Exception {
        mockMvc.perform(multipart("/v1/analyze").file(TEXT).header("X-API-Key", "test-key-123"))
                .andExpect(status().isOk());
    }

    @Test
    void theHealthCheckTheCategoriesAndTheSwaggerDocumentStayOpen() throws Exception {
        mockMvc.perform(get("/v1/health")).andExpect(status().isOk());
        mockMvc.perform(get("/v1/categories")).andExpect(status().isOk());
        mockMvc.perform(get("/v3/api-docs")).andExpect(status().isOk());
    }
}
