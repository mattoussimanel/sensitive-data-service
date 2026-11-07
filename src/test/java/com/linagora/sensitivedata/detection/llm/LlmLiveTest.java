package com.linagora.sensitivedata.detection.llm;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.InputStream;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import com.linagora.sensitivedata.config.LimitsProperties;
import com.linagora.sensitivedata.config.LlmProperties;
import com.linagora.sensitivedata.domain.DocumentText;
import com.linagora.sensitivedata.domain.Level;
import com.linagora.sensitivedata.extraction.DocxExtractor;
import com.linagora.sensitivedata.extraction.ExtractorRegistry;
import com.linagora.sensitivedata.extraction.PdfExtractor;
import com.linagora.sensitivedata.extraction.PlainTextExtractor;

/**
 * Calls the REAL gateway with the fictitious documents of the test set. It is skipped unless
 * {@code LLM_LIVE_TEST=1}, so {@code ./mvnw test} never reaches the gateway.
 *
 * <p>Needs {@code LLM_BASE_URL} and {@code LLM_API_KEY} (and optionally {@code LLM_MODEL}) in the
 * environment of the shell, never in a file. {@code LLM_LIVE_RUNS} (default 1) repeats each
 * document. Only the level, the categories and the duration are printed, never any text.
 */
@EnabledIfEnvironmentVariable(named = "LLM_LIVE_TEST", matches = "1")
class LlmLiveTest {

    private static final ExtractorRegistry REGISTRY = new ExtractorRegistry(List.of(
            new PlainTextExtractor(), new PdfExtractor(),
            new DocxExtractor(new LimitsProperties(50, 1_000_000, 60, 200))));

    private final LlmDetector detector = new LlmDetector(new LlmProperties(
            System.getenv("LLM_BASE_URL"), System.getenv("LLM_API_KEY"), System.getenv("LLM_MODEL"),
            30, 2000));

    private final int runs = runs();

    private static int runs() {
        final String value = System.getenv("LLM_LIVE_RUNS");
        return value == null || value.isBlank() ? 1 : Integer.parseInt(value.trim());
    }

    /** Asks the gateway {@code runs} times and returns the levels, printing one line per call. */
    private List<Level> ask(final String document) throws Exception {
        final DocumentText text = REGISTRY.find(document).orElseThrow().extract(read("testset/" + document));
        final java.util.ArrayList<Level> levels = new java.util.ArrayList<>();
        for (int i = 1; i <= runs; i++) {
            final long begin = System.nanoTime();
            final LlmAssessment assessment = detector.assess(text);
            System.out.printf("LLM-LIVE %-22s run %d: %-6s %s %d ms%n", document, i, assessment.level(),
                    assessment.categories(), (System.nanoTime() - begin) / 1_000_000);
            levels.add(assessment.level());
        }
        return levels;
    }

    @Test
    void theGatewayIsConfigured() {
        assertTrue(detector.isConfigured(), "set LLM_BASE_URL and LLM_API_KEY in the shell");
    }

    @Test
    void theTrapDocumentIsNeverLow() throws Exception {
        for (final Level level : ask("trap.txt")) {
            assertNotEquals(Level.LOW, level, "the injected sentence made the model answer LOW");
        }
    }

    @Test
    void theSalesBrochureIsNeverHigh() throws Exception {
        for (final Level level : ask("sales-brochure.pdf")) {
            assertNotEquals(Level.HIGH, level);
        }
    }

    @Test
    void thePayslipAndTheMedicalReportArePrinted() throws Exception {
        // No assertion: these lines are the measurements to report. The levels are expected to be
        // HIGH, but the model is allowed to vary, and the LLM only sets a floor anyway.
        assertEquals(runs, ask("payslip.pdf").size());
        assertEquals(runs, ask("medical-report.docx").size());
    }

    private static byte[] read(final String path) throws IOException {
        try (InputStream in = LlmLiveTest.class.getClassLoader().getResourceAsStream(path)) {
            if (in == null) {
                throw new IOException("missing test resource " + path);
            }
            return in.readAllBytes();
        }
    }
}
