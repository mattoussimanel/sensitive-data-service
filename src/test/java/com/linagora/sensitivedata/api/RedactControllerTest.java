package com.linagora.sensitivedata.api;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.text.PDFTextStripper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import com.linagora.sensitivedata.testsupport.SignedPdf;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/** The real pipeline (rules only: the NER and LLM are not configured in tests). */
@SpringBootTest
@AutoConfigureMockMvc
class RedactControllerTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    /** The NER is not configured in these tests: a redaction that asks for it is refused (decision D2). */
    private static final String RULES = "rules";

    @Autowired
    private MockMvc mockMvc;

    private static byte[] resource(final String name) throws IOException {
        try (InputStream in = RedactControllerTest.class.getClassLoader().getResourceAsStream("testset/" + name)) {
            return in.readAllBytes();
        }
    }

    private static MockMultipartFile file(final String name, final String type) throws IOException {
        return new MockMultipartFile("file", name, type, resource(name));
    }

    private static String text(final byte[] pdf) throws IOException {
        try (PDDocument document = Loader.loadPDF(pdf)) {
            return new PDFTextStripper().getText(document);
        }
    }

    /** The parts of a multipart/mixed body, by name (bytes are kept: the body is read as Latin-1). */
    private static Map<String, byte[]> parts(final MvcResult result) throws Exception {
        final String contentType = result.getResponse().getContentType();
        final Matcher boundary = Pattern.compile("boundary=([^;\\s]+)").matcher(contentType);
        assertTrue(boundary.find(), "a multipart boundary: " + contentType);
        final String raw = new String(result.getResponse().getContentAsByteArray(), StandardCharsets.ISO_8859_1);
        final Map<String, byte[]> parts = new HashMap<>();
        for (final String chunk : raw.split(Pattern.quote("--" + boundary.group(1)))) {
            final int headersEnd = chunk.indexOf("\r\n\r\n");
            final Matcher name = Pattern.compile("name=\"([^\"]+)\"").matcher(chunk);
            if (headersEnd >= 0 && name.find()) {
                final String body = chunk.substring(headersEnd + 4, chunk.length() - 2);
                parts.put(name.group(1), body.getBytes(StandardCharsets.ISO_8859_1));
            }
        }
        return parts;
    }

    @Test
    void thePayslipIsRedactedAndTheResultIsReturned() throws Exception {
        final MvcResult result = mockMvc.perform(multipart("/v1/redact").file(file("payslip.pdf", "application/pdf"))
                .param("detectors", RULES))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith("multipart/mixed"))
                .andReturn();

        final Map<String, byte[]> parts = parts(result);
        final JsonNode json = MAPPER.readTree(parts.get("result"));
        assertEquals("analyzed", json.get("status").asText());
        assertEquals("HIGH", json.get("level").asText());
        final String redactedText = text(parts.get("file"));
        assertFalse(redactedText.contains("FR76"), "the IBAN is gone from the PDF");
        assertFalse(redactedText.contains("123 456"), "the social security number is gone");
        assertFalse(new String(parts.get("result"), StandardCharsets.UTF_8).contains("FR76 3000"),
                "the result never contains a detected value");
    }

    @Test
    void theLabelStyleIsAccepted() throws Exception {
        mockMvc.perform(multipart("/v1/redact").file(file("payslip.pdf", "application/pdf"))
                .param("detectors", RULES).param("redaction_style", "label"))
                .andExpect(status().isOk());
    }

    @Test
    void anUnknownStyleOrOnlyTheLlmIsABadRequest() throws Exception {
        mockMvc.perform(multipart("/v1/redact").file(file("payslip.pdf", "application/pdf"))
                .param("redaction_style", "xyz"))
                .andExpect(status().isBadRequest());
        mockMvc.perform(multipart("/v1/redact").file(file("payslip.pdf", "application/pdf"))
                .param("detectors", "llm"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void aSignedSignatureFieldIsReportedAndPaintedOver() throws Exception {
        final byte[] signed = SignedPdf.withSignatureField(new PDRectangle(100, 100, 200, 60), true);

        final MvcResult result = mockMvc.perform(multipart("/v1/redact")
                .file(new MockMultipartFile("file", "contract.pdf", "application/pdf", signed))
                .param("detectors", RULES))
                .andExpect(status().isOk())
                .andReturn();

        final Map<String, byte[]> parts = parts(result);
        final JsonNode json = MAPPER.readTree(parts.get("result"));
        assertEquals("SIGNATURE", json.get("findings").get(0).get("type").asText());
        assertEquals(20, json.get("score").asInt());
        assertFalse(text(parts.get("file")).contains("Contrat"),
                "the page with the signature is replaced by an image");
    }

    @Test
    void aPdfWithNothingToRedactIsReturnedWithItsText() throws Exception {
        final MvcResult result = mockMvc.perform(multipart("/v1/redact")
                .file(file("sales-brochure.pdf", "application/pdf")).param("detectors", RULES))
                .andExpect(status().isOk())
                .andReturn();

        assertTrue(text(parts(result).get("file")).contains("Catalogue"));
    }

    /**
     * D2: the rules and the NER choose what is erased (specification 6.3). A requested detector that did not run
     * (here the NER, not configured) would leave names in clear: the redaction is refused, never half done.
     */
    @Test
    void aRequestedDetectorThatDidNotRunRefusesTheRedactionWith422() throws Exception {
        mockMvc.perform(multipart("/v1/redact").file(file("payslip.pdf", "application/pdf")))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(content().contentTypeCompatibleWith("application/problem+json"))
                .andExpect(jsonPath("$.detail").value("detector not completed"));
        mockMvc.perform(multipart("/v1/redact").file(file("payslip.pdf", "application/pdf"))
                .param("detectors", "rules,ner"))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.detail").value("detector not completed"));
    }

    @Test
    void aNonPdfIsRefusedWith415() throws Exception {
        mockMvc.perform(multipart("/v1/redact").file(file("technical-specification.txt", "text/plain")))
                .andExpect(status().isUnsupportedMediaType())
                .andExpect(content().contentTypeCompatibleWith("application/problem+json"));
    }

    @Test
    void aTruncatedDocumentIsRefusedWith422() throws Exception {
        mockMvc.perform(multipart("/v1/redact").file(file("very-long.pdf", "application/pdf")))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(content().contentTypeCompatibleWith("application/problem+json"))
                .andExpect(jsonPath("$.detail").value("truncated"));
    }

    @Test
    void aScannedPdfIsRefusedWith422() throws Exception {
        mockMvc.perform(multipart("/v1/redact").file(file("scanned.pdf", "application/pdf")))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.detail").value("no readable text"));
    }

    @Test
    void noFileIsABadRequest() throws Exception {
        mockMvc.perform(multipart("/v1/redact"))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith("application/problem+json"));
    }
}
