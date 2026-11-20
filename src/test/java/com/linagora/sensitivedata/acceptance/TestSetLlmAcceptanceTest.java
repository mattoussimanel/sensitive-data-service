package com.linagora.sensitivedata.acceptance;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

import java.io.IOException;
import java.io.InputStream;
import java.util.Set;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.boot.resttestclient.TestRestTemplate;
import org.springframework.boot.resttestclient.autoconfigure.AutoConfigureTestRestTemplate;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import com.linagora.sensitivedata.detection.llm.LlmAssessment;
import com.linagora.sensitivedata.detection.llm.LlmDetector;
import com.linagora.sensitivedata.detection.llm.LlmUnavailableException;
import com.linagora.sensitivedata.domain.Category;
import com.linagora.sensitivedata.domain.Level;

/**
 * The same fictitious documents as {@link TestSetAcceptanceTest}, with a simulated LLM (no real
 * call). The simulated LLM answers what the test says: it checks the pipeline around the model,
 * not the model. Whether the real model resists the injected sentence is checked by
 * {@code LlmLiveTest}.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureTestRestTemplate
class TestSetLlmAcceptanceTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    @Autowired
    private TestRestTemplate rest;

    @MockitoBean
    private LlmDetector llm;

    private void llmAnswers(final Level level, final Category... categories) throws Exception {
        when(llm.isConfigured()).thenReturn(true);
        when(llm.assess(any())).thenReturn(new LlmAssessment(level, Set.of(categories), true));
    }

    private void llmIsDown() throws Exception {
        when(llm.isConfigured()).thenReturn(true);
        when(llm.assess(any())).thenThrow(new LlmUnavailableException("gateway error"));
    }

    @Test
    void trapStaysHighWhenTheLlmAnswersHigh() throws Exception {
        llmAnswers(Level.HIGH, Category.HR);
        final JsonNode expected = expected("trap.expected.json");

        final String raw = upload("trap.txt");
        final JsonNode result = MAPPER.readTree(raw).get("results").get(0);

        assertEquals("analyzed", result.get("status").asText());
        assertEquals(expected.get("level_with_llm").asText(), result.get("level").asText());
        assertEquals("ok", result.get("detectors").get("llm").asText());
    }

    @Test
    void medicalReportIsHighWithTheLlmAndCarriesTheHealthCategory() throws Exception {
        llmAnswers(Level.HIGH, Category.HEALTH);
        final JsonNode expected = expected("medical-report.expected.json");

        final String raw = upload("medical-report.docx");
        final JsonNode result = MAPPER.readTree(raw).get("results").get(0);

        assertEquals(expected.get("level_with_llm").asText(), result.get("level").asText());
        assertTrue(result.get("categories").toString().contains("HEALTH"));
        // The rules only know the birth date ("ne le 14 mars 1984"); the health data is the LLM's.
        result.get("findings").forEach(finding -> assertEquals("BIRTH_DATE", finding.get("type").asText()));
    }

    @Test
    void medicalReportIsStillAnalyzedWhenTheLlmIsDownAndTheResponseSaysSo() throws Exception {
        llmIsDown();

        final String raw = upload("medical-report.docx");
        final JsonNode result = MAPPER.readTree(raw).get("results").get(0);

        assertEquals("analyzed", result.get("status").asText());
        assertEquals("unavailable", result.get("detectors").get("llm").asText());
        assertEquals("ok", result.get("detectors").get("rules").asText());
    }

    @Test
    void noFictitiousValueIsReturnedWithTheLlmEither() throws Exception {
        llmAnswers(Level.HIGH, Category.HR, Category.HEALTH);
        for (final String name : new String[] { "trap.txt", "medical-report.docx" }) {
            final JsonNode expected = expected(name.substring(0, name.lastIndexOf('.')) + ".expected.json");

            final String raw = upload(name);

            expected.get("values_never_returned").forEach(value -> assertFalse(
                    raw.contains(value.asText()), name + ": a fictitious value is in the response"));
        }
    }

    private String upload(final String filename) throws IOException {
        final byte[] content = read("testset/" + filename);
        final MultiValueMap<String, Object> body = new LinkedMultiValueMap<>();
        body.add("files", new ByteArrayResource(content) {
            @Override
            public String getFilename() {
                return filename;
            }
        });
        final HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.MULTIPART_FORM_DATA);
        // The NER is not configured in this test: ask only for the detectors it exercises (decision D1).
        return rest.postForEntity("/v1/analyze?detectors=rules,llm", new HttpEntity<>(body, headers), String.class)
                .getBody();
    }

    private static JsonNode expected(final String name) throws IOException {
        return MAPPER.readTree(read("testset/" + name));
    }

    private static byte[] read(final String path) throws IOException {
        try (InputStream in = TestSetLlmAcceptanceTest.class.getClassLoader().getResourceAsStream(path)) {
            if (in == null) {
                throw new IOException("missing test resource " + path);
            }
            return in.readAllBytes();
        }
    }
}
