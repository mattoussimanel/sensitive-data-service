package com.linagora.sensitivedata.acceptance;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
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
import com.linagora.sensitivedata.detection.DetectorUnavailableException;
import com.linagora.sensitivedata.detection.ner.NerDetector;
import com.linagora.sensitivedata.domain.DocumentText;
import com.linagora.sensitivedata.domain.EntityType;
import com.linagora.sensitivedata.domain.Match;
import com.linagora.sensitivedata.domain.PageText;

/**
 * The fictitious documents with a simulated NER (no container, no model). The simulated NER
 * returns what the test says: this checks the pipeline and the score around the model. The real
 * model is measured in {@code ner-service/eval}.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureTestRestTemplate
class TestSetNerAcceptanceTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    @Autowired
    private TestRestTemplate rest;

    @MockitoSpyBean
    private NerDetector ner;

    @Test
    void theCustomerExportReachesHighWhenTheNerFindsTheNames() throws Exception {
        doReturn(true).when(ner).isAvailable();
        doAnswer(invocation -> firstWordOfEachLine(invocation.getArgument(0))).when(ner).detect(any(), any());

        final JsonNode result = analyze("customer-export.csv");

        assertEquals("HIGH", result.get("level").asText());
        assertEquals("ok", result.get("detectors").get("ner").asText());
        assertTrue(result.get("findings").toString().contains("PERSON"));
    }

    @Test
    void thePayslipShowsTheNamesAddressAndSalary() throws Exception {
        doReturn(true).when(ner).isAvailable();
        doAnswer(invocation -> {
            final String text = ((DocumentText) invocation.getArgument(0)).pages().get(0).text();
            return List.of(span(EntityType.PERSON, text, "Camille Moreau"),
                    span(EntityType.ADDRESS, text, "12 rue des Lilas, 75011 Paris"),
                    span(EntityType.SALARY, text, "3 200,00 EUR"));
        }).when(ner).detect(any(), any());

        final String raw = upload("payslip.pdf");
        final JsonNode result = MAPPER.readTree(raw).get("results").get(0);

        final String findings = result.get("findings").toString();
        assertTrue(findings.contains("PERSON") && findings.contains("ADDRESS") && findings.contains("SALARY"));
        assertEquals("HIGH", result.get("level").asText());
        assertFalse(raw.contains("Camille Moreau"), "the response never contains a detected value");
    }

    @Test
    void theIdentityCopyIsHighWhenTheNerFindsItsFourItems() throws Exception {
        doReturn(true).when(ner).isAvailable();
        doAnswer(invocation -> {
            final String text = ((DocumentText) invocation.getArgument(0)).pages().get(0).text();
            return List.of(span(EntityType.PERSON, text, "Emma Roux"),
                    span(EntityType.BIRTH_DATE, text, "02/09/1991"),
                    span(EntityType.ID_NUMBER, text, "22AB12345"),
                    span(EntityType.ADDRESS, text, "5 rue Victor Hugo, 44000 Nantes"));
        }).when(ner).detect(any(), any());

        final String raw = upload("id-copy.pdf");
        final JsonNode result = MAPPER.readTree(raw).get("results").get(0);

        assertEquals("HIGH", result.get("level").asText());
        assertTrue(result.get("categories").toString().contains("IDENTITY"));
        for (final String value : List.of("Emma Roux", "22AB12345", "02/09/1991", "5 rue Victor Hugo")) {
            assertFalse(raw.contains(value), "the response never contains a detected value");
        }
    }

    @Test
    void theCustomerLetterIsMediumWithANameAndAnAddress() throws Exception {
        doReturn(true).when(ner).isAvailable();
        // The real model returns the street and the city as two addresses.
        doAnswer(invocation -> {
            final String text = ((DocumentText) invocation.getArgument(0)).pages().get(0).text();
            return List.of(span(EntityType.PERSON, text, "Sofia Laurent"),
                    span(EntityType.ADDRESS, text, "8 avenue des Tilleuls"),
                    span(EntityType.ADDRESS, text, "69003 Lyon"));
        }).when(ner).detect(any(), any());

        final JsonNode result = analyze("customer-letter.docx");

        assertEquals("MEDIUM", result.get("level").asText(), "specification: a name and an address");
    }

    @Test
    void whenTheNerIsDownTheResponseSaysSoAndHasNoLevelButKeepsTheFindingsOfTheRules() throws Exception {
        doReturn(true).when(ner).isAvailable();
        doThrow(DetectorUnavailableException.timeout()).when(ner).detect(any(), any());

        final JsonNode result = analyze("customer-export.csv");

        assertEquals("timeout", result.get("detectors").get("ner").asText());
        // Decision D1: a requested detector that did not finish leaves no level and no score (the rules alone
        // had given MEDIUM), the file is not complete, and what the rules found stays visible.
        assertFalse(result.has("level"));
        assertFalse(result.has("score"));
        assertFalse(result.get("complete").asBoolean());
        assertTrue(result.get("findings").toString().contains("EMAIL"));
    }

    /** One PERSON match on the first word of every line after the header, like a model would. */
    private static List<Match> firstWordOfEachLine(final DocumentText text) {
        final List<Match> matches = new ArrayList<>();
        for (final PageText page : text.pages()) {
            int offset = 0;
            boolean header = true;
            for (final String line : page.text().split("\n", -1)) {
                if (!header && line.length() > 5) {
                    matches.add(new Match(EntityType.PERSON, page.number(), offset, offset + 5, 0.9));
                }
                header = false;
                offset += line.length() + 1;
            }
        }
        return matches;
    }

    private static Match span(final EntityType type, final String text, final String value) {
        final int start = text.indexOf(value);
        return new Match(type, 1, start, start + value.length(), 0.9);
    }

    private JsonNode analyze(final String filename) throws IOException {
        return MAPPER.readTree(upload(filename)).get("results").get(0);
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
        return rest.postForEntity("/v1/analyze", new HttpEntity<>(body, headers), String.class).getBody();
    }

    private static byte[] read(final String path) throws IOException {
        try (InputStream in = TestSetNerAcceptanceTest.class.getClassLoader().getResourceAsStream(path)) {
            if (in == null) {
                throw new IOException("missing test resource " + path);
            }
            return in.readAllBytes();
        }
    }
}
