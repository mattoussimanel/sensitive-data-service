package com.linagora.sensitivedata.api;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.matchesPattern;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockMultipartHttpServletRequestBuilder;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.classic.spi.IThrowableProxy;
import ch.qos.logback.core.read.ListAppender;

@SpringBootTest
@AutoConfigureMockMvc
class AnalyzeControllerTest {

    private static final String IBAN = "FR76 3000 6000 0112 3456 7890 189";
    private static final String NIR = "2 85 05 75 123 456 23";
    private static final String PAYSLIP = "Payslip\nNIR " + NIR + "\nIBAN " + IBAN + "\n";

    @Autowired
    private MockMvc mockMvc;

    private static MockMultipartFile file(final String name, final String content) {
        return new MockMultipartFile("files", name, "application/octet-stream",
                content.getBytes(StandardCharsets.UTF_8));
    }

    private static MockMultipartHttpServletRequestBuilder post(final MockMultipartFile... files) {
        final MockMultipartHttpServletRequestBuilder builder = multipart("/v1/analyze");
        for (final MockMultipartFile file : files) {
            builder.file(file);
        }
        return builder;
    }

    @Test
    void analyzesTwoFilesIndependently() throws Exception {
        // Rules only: the NER is not configured in this test and would leave no level (decision D1).
        mockMvc.perform(post(file("payslip.txt", PAYSLIP), file("bad.pdf", "not a pdf")).param("detectors", "rules"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.schema_version").value("1"))
                .andExpect(jsonPath("$.results", hasSize(2)))
                .andExpect(jsonPath("$.results[0].filename").value("payslip.txt"))
                .andExpect(jsonPath("$.results[0].status").value("analyzed"))
                .andExpect(jsonPath("$.results[0].level").value("HIGH"))
                .andExpect(jsonPath("$.results[0].score").value(80))
                .andExpect(jsonPath("$.results[1].filename").value("bad.pdf"))
                .andExpect(jsonPath("$.results[1].status").value("skipped"))
                .andExpect(jsonPath("$.results[1].reason").value("corrupted file"))
                .andExpect(jsonPath("$.results[1].reason_code").value("CORRUPTED_FILE"))
                .andExpect(jsonPath("$.results[0].reason_code").doesNotExist())
                .andExpect(jsonPath("$.results[1].level").doesNotExist());
    }

    /**
     * D1: with the default detectors the NER is requested; here it is not configured, so it did not run. The answer
     * says so (`complete: false`), has no score and no level, and keeps what the rules found.
     */
    @Test
    void aRequestedDetectorThatDidNotRunLeavesNoLevelAndTheFileIsNotComplete() throws Exception {
        mockMvc.perform(post(file("payslip.txt", PAYSLIP)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.results[0].status").value("analyzed"))
                .andExpect(jsonPath("$.results[0].detectors.ner").value("unavailable"))
                .andExpect(jsonPath("$.results[0].complete").value(false))
                .andExpect(jsonPath("$.results[0].level").doesNotExist())
                .andExpect(jsonPath("$.results[0].score").doesNotExist())
                .andExpect(jsonPath("$.results[0].findings", hasSize(2)));
    }

    /** D6: the caller's own identifiers come back in the order of the files, for analysed and skipped files. */
    @Test
    void documentIdsComeBackInTheOrderOfTheFiles() throws Exception {
        mockMvc.perform(post(file("a.txt", PAYSLIP), file("bad.pdf", "not a pdf"))
                .param("detectors", "rules").param("document_ids", "doc-1,Drive:node_2.v3"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.results[0].document_id").value("doc-1"))
                .andExpect(jsonPath("$.results[1].document_id").value("Drive:node_2.v3"))
                .andExpect(jsonPath("$.results[1].status").value("skipped"));
    }

    @Test
    void withoutDocumentIdsNoResultHasOne() throws Exception {
        mockMvc.perform(post(file("a.txt", PAYSLIP)).param("detectors", "rules"))
                .andExpect(jsonPath("$.results[0].document_id").doesNotExist());
    }

    @Test
    void spacesAroundADocumentIdAreIgnored() throws Exception {
        mockMvc.perform(post(file("a.txt", PAYSLIP), file("b.txt", PAYSLIP)).param("detectors", "rules")
                .param("document_ids", " one , two "))
                .andExpect(jsonPath("$.results[0].document_id").value("one"))
                .andExpect(jsonPath("$.results[1].document_id").value("two"));
    }

    /** Same characters and length as X-Request-Id; anything else, or a wrong count, is a 400 naming the parameter. */
    @ParameterizedTest
    @ValueSource(strings = {"doc 1,doc2", "doc<1>,doc2", "doc1,", ",doc2", "doc1,,doc2", "doc1",
            "doc1,doc2,doc3", "déjà,doc2"})
    void anInvalidListOfDocumentIdsIsABadRequestThatNeverEchoesTheValue(final String documentIds) throws Exception {
        mockMvc.perform(post(file("a.txt", PAYSLIP), file("b.txt", PAYSLIP)).param("document_ids", documentIds))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith("application/problem+json"))
                .andExpect(jsonPath("$.detail").value("Invalid value for parameter 'document_ids'"));
    }

    @Test
    void aDocumentIdOf129CharactersIsRefusedAndOneOf128IsKept() throws Exception {
        mockMvc.perform(post(file("a.txt", PAYSLIP)).param("document_ids", "x".repeat(129)))
                .andExpect(status().isBadRequest());
        mockMvc.perform(post(file("a.txt", PAYSLIP)).param("detectors", "rules")
                .param("document_ids", "x".repeat(128)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.results[0].document_id").value("x".repeat(128)));
    }

    @Test
    void whenEveryRequestedDetectorRanTheFileIsComplete() throws Exception {
        mockMvc.perform(post(file("payslip.txt", PAYSLIP)).param("detectors", "rules"))
                .andExpect(jsonPath("$.results[0].complete").value(true));
    }

    /** D10: an open service has one client, "default", whose policy is: low allow, medium review, high block. */
    @Test
    void theDefaultClientGetsTheDefaultDecision() throws Exception {
        mockMvc.perform(post(file("payslip.txt", PAYSLIP)).param("detectors", "rules"))
                .andExpect(jsonPath("$.results[0].level").value("HIGH"))
                .andExpect(jsonPath("$.results[0].decision").value("block"))
                .andExpect(jsonPath("$.results[0].decision_reasons[0]").value("LEVEL_HIGH"));
        mockMvc.perform(post(file("note.txt", "Rien de personnel ici, seulement un texte banal.")).param("detectors", "rules"))
                .andExpect(jsonPath("$.results[0].level").value("LOW"))
                .andExpect(jsonPath("$.results[0].decision").value("allow"));
    }

    @Test
    void anIncompleteAnalysisIsAReviewNeverAnAllow() throws Exception {
        mockMvc.perform(post(file("note.txt", "Rien de personnel ici, seulement un texte banal.")))
                .andExpect(jsonPath("$.results[0].complete").value(false))
                .andExpect(jsonPath("$.results[0].decision").value("review"))
                .andExpect(jsonPath("$.results[0].decision_reasons[0]").value("INCOMPLETE_ANALYSIS"));
    }

    @Test
    void responseNeverContainsTheValues() throws Exception {
        mockMvc.perform(post(file("payslip.txt", PAYSLIP)))
                .andExpect(status().isOk())
                .andExpect(content().string(not(containsString("FR76"))))
                .andExpect(content().string(not(containsString("285057512345623"))))
                .andExpect(content().string(not(containsString("123 456"))));
    }

    @Test
    void missingFilesFieldGives400ProblemJson() throws Exception {
        mockMvc.perform(multipart("/v1/analyze"))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith("application/problem+json"))
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.title").isNotEmpty());
    }

    @Test
    void invalidDetectorNameGives400() throws Exception {
        mockMvc.perform(post(file("a.txt", "hello")).param("detectors", "rules,foo"))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith("application/problem+json"))
                .andExpect(jsonPath("$.detail").value(containsString("detectors")));
    }

    @Test
    void invalidCategoryGives400() throws Exception {
        mockMvc.perform(post(file("a.txt", "hello")).param("categories", "IDENTITY,NOPE"))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith("application/problem+json"));
    }

    @Test
    void invalidIncludeLocationsGives400() throws Exception {
        mockMvc.perform(post(file("a.txt", "hello")).param("include_locations", "maybe"))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith("application/problem+json"));
    }

    @Test
    void detectorsAndCategoriesAreCaseInsensitiveAndTrimmed() throws Exception {
        mockMvc.perform(post(file("payslip.txt", PAYSLIP)).param("detectors", " Rules ")
                .param("categories", "financial"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.results[0].categories[0]").value("FINANCIAL"))
                .andExpect(jsonPath("$.results[0].findings", hasSize(1)));
    }

    @Test
    void includeLocationsFalseOmitsLocations() throws Exception {
        mockMvc.perform(post(file("payslip.txt", PAYSLIP)).param("include_locations", "false"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.results[0].locations").doesNotExist())
                .andExpect(jsonPath("$.results[0].findings", hasSize(2)));
    }

    @Test
    void locationsAreReturnedByDefault() throws Exception {
        mockMvc.perform(post(file("payslip.txt", PAYSLIP)))
                .andExpect(jsonPath("$.results[0].locations", hasSize(2)))
                .andExpect(jsonPath("$.results[0].locations[0].type").value("FR_NIR"))
                .andExpect(jsonPath("$.results[0].locations[0].page").value(1));
    }

    @Test
    void requestIdIsEchoed() throws Exception {
        mockMvc.perform(post(file("a.txt", "hello")).header("X-Request-Id", "abc"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.request_id").value("abc"));
    }

    @Test
    void requestIdIsGeneratedWhenAbsent() throws Exception {
        mockMvc.perform(post(file("a.txt", "hello")))
                .andExpect(jsonPath("$.request_id").value(matchesPattern("[0-9a-f-]{36}")));
    }

    @Test
    void unsafeRequestIdIsReplaced() throws Exception {
        mockMvc.perform(post(file("a.txt", "hello")).header("X-Request-Id", "bad id <script>"))
                .andExpect(jsonPath("$.request_id").value(matchesPattern("[0-9a-f-]{36}")));
    }

    @Test
    void filenameIsReducedToItsBaseName() throws Exception {
        mockMvc.perform(post(file("../../etc/secret.txt", "hello"), file("C:\\dir\\b.txt", "hello")))
                .andExpect(jsonPath("$.results[0].filename").value("secret.txt"))
                .andExpect(jsonPath("$.results[1].filename").value("b.txt"));
    }

    @Test
    void logsNeverContainDocumentContent() throws Exception {
        final Logger root = (Logger) LoggerFactory.getLogger(Logger.ROOT_LOGGER_NAME);
        final Level previous = root.getLevel();
        final ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        root.addAppender(appender);
        root.setLevel(Level.DEBUG);
        try {
            mockMvc.perform(post(file("payslip.txt", PAYSLIP), file("bad.pdf", PAYSLIP),
                    file("bad.docx", PAYSLIP))).andExpect(status().isOk());
            mockMvc.perform(post(file("a.txt", PAYSLIP)).param("detectors", "nope"))
                    .andExpect(status().isBadRequest());
        } finally {
            root.detachAppender(appender);
            root.setLevel(previous);
        }

        assertFalse(appender.list.isEmpty(), "the test must capture some logs to mean anything");
        for (final ILoggingEvent event : appender.list) {
            final StringBuilder text = new StringBuilder(event.getFormattedMessage());
            for (IThrowableProxy proxy = event.getThrowableProxy(); proxy != null; proxy = proxy.getCause()) {
                text.append(proxy.getMessage());
            }
            final String line = text.toString();
            assertFalse(line.contains("FR76") || line.contains("7630006000011234567890189")
                    || line.contains("285057512345623") || line.contains("2 85 05 75"), line);
        }
        assertTrue(appender.list.size() > 0);
    }

    /**
     * D6, specification 3.1 and 3.2: the identifier the caller gives is data of the caller, never written to the
     * logs: not in a message, not in an exception message, not in the context of a log line. Valid and invalid.
     */
    @Test
    void documentIdsAreNeverWrittenToTheLogs() throws Exception {
        final String valid = "SECRETDOC-98765";
        final String invalid = "SECRET DOC 98765<x>";
        final Logger root = (Logger) LoggerFactory.getLogger(Logger.ROOT_LOGGER_NAME);
        final Level previous = root.getLevel();
        final ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        root.addAppender(appender);
        root.setLevel(Level.DEBUG);
        try {
            mockMvc.perform(post(file("a.txt", PAYSLIP)).param("document_ids", valid))
                    .andExpect(status().isOk());
            mockMvc.perform(post(file("bad.pdf", "not a pdf")).param("document_ids", valid))
                    .andExpect(status().isOk());
            mockMvc.perform(post(file("a.txt", PAYSLIP)).param("document_ids", invalid))
                    .andExpect(status().isBadRequest());
        } finally {
            root.detachAppender(appender);
            root.setLevel(previous);
        }

        assertFalse(appender.list.isEmpty(), "the test must capture some logs to mean anything");
        for (final ILoggingEvent event : appender.list) {
            final StringBuilder text = new StringBuilder(event.getFormattedMessage());
            text.append(event.getMDCPropertyMap());
            for (IThrowableProxy proxy = event.getThrowableProxy(); proxy != null; proxy = proxy.getCause()) {
                text.append(proxy.getMessage());
            }
            final String line = text.toString();
            assertFalse(line.contains("SECRET") || line.contains("98765"), line);
        }
    }
}
