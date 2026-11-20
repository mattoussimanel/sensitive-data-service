package com.linagora.sensitivedata.analysis;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.junit.jupiter.api.Test;

import tools.jackson.databind.ObjectMapper;
import com.linagora.sensitivedata.api.dto.FileResult;
import com.linagora.sensitivedata.api.dto.FindingDto;
import com.linagora.sensitivedata.config.LimitsProperties;
import com.linagora.sensitivedata.config.LlmProperties;
import com.linagora.sensitivedata.detection.llm.LlmDetector;
import com.linagora.sensitivedata.config.ScoringProperties;
import com.linagora.sensitivedata.detection.Detector;
import com.linagora.sensitivedata.detection.rules.CreditCardRule;
import com.linagora.sensitivedata.detection.rules.EmailRule;
import com.linagora.sensitivedata.detection.rules.IbanRule;
import com.linagora.sensitivedata.detection.rules.NirRule;
import com.linagora.sensitivedata.detection.rules.PhoneRule;
import com.linagora.sensitivedata.detection.rules.RulesDetector;
import com.linagora.sensitivedata.detection.rules.SirenRule;
import com.linagora.sensitivedata.detection.rules.SiretRule;
import com.linagora.sensitivedata.domain.Category;
import com.linagora.sensitivedata.domain.DetectorName;
import com.linagora.sensitivedata.domain.DocumentText;
import com.linagora.sensitivedata.domain.EntityType;
import com.linagora.sensitivedata.domain.Level;
import com.linagora.sensitivedata.domain.Match;
import com.linagora.sensitivedata.domain.ReasonCode;
import com.linagora.sensitivedata.extraction.CsvExtractor;
import com.linagora.sensitivedata.extraction.DocxExtractor;
import com.linagora.sensitivedata.extraction.ExtractorRegistry;
import com.linagora.sensitivedata.extraction.PdfExtractor;
import com.linagora.sensitivedata.extraction.PlainTextExtractor;
import com.linagora.sensitivedata.extraction.TextExtractor;
import com.linagora.sensitivedata.extraction.UnreadableDocumentException;
import com.linagora.sensitivedata.scoring.ScoreCalculator;

class AnalysisServiceTest {

    private static final String IBAN = "FR76 3000 6000 0112 3456 7890 189";
    private static final String NIR = "2 85 05 75 123 456 23";
    private static final String PAYSLIP = "Payslip\nNIR " + NIR + "\nIBAN " + IBAN + "\n";

    private static final Map<String, Integer> WEIGHTS = Map.ofEntries(Map.entry("FR_NIR", 45),
            Map.entry("IBAN", 35), Map.entry("CREDIT_CARD", 35), Map.entry("PHONE", 5),
            Map.entry("EMAIL", 5), Map.entry("SIRET", 3), Map.entry("SIREN", 3));

    private static LimitsProperties limits(final int maxFileMb, final int maxTextChars,
            final int maxSeconds, final int maxDecompressedMb) {
        return new LimitsProperties(maxFileMb, maxTextChars, maxSeconds, maxDecompressedMb);
    }

    private static RulesDetector realRules() {
        return new RulesDetector(List.of(new IbanRule(), new CreditCardRule(), new NirRule(),
                new SiretRule(), new SirenRule(), new PhoneRule(), new EmailRule()));
    }

    private static AnalysisService service(final LimitsProperties limits) {
        return service(limits, List.of(realRules()));
    }

    private static AnalysisService service(final LimitsProperties limits, final List<Detector> detectors) {
        final ExtractorRegistry registry = new ExtractorRegistry(List.of(new PlainTextExtractor(),
                new CsvExtractor(), new PdfExtractor(), new DocxExtractor(limits)));
        return serviceWith(registry, limits, detectors);
    }

    private static AnalysisService serviceWith(final ExtractorRegistry registry,
            final LimitsProperties limits, final List<Detector> detectors) {
        final ScoreCalculator calculator = new ScoreCalculator(
                new ScoringProperties(WEIGHTS, 30, 70, 0.10, 10));
        return new AnalysisService(registry, detectors, calculator, limits,
                new LlmDetector(new LlmProperties("", "", "m", 5, 2000)));
    }

    private final AnalysisService service = service(limits(50, 1_000_000, 60, 200));

    private static byte[] bytes(final String text) {
        return text.getBytes(StandardCharsets.UTF_8);
    }

    private FileResult analyze(final String filename, final String text) {
        return service.analyze(filename, bytes(text), AnalysisOptions.defaults());
    }

    @Test
    void unsupportedExtensionIsSkipped() {
        final FileResult result = analyze("x.xlsx", "data");

        assertEquals(FileResult.Status.skipped, result.status());
        assertEquals("unsupported format", result.reason());
        assertEquals(ReasonCode.UNSUPPORTED_FORMAT, result.reasonCode());
        assertNull(result.level());
        assertNull(result.score());
    }

    @Test
    void noExtensionAndNullNameAreSkippedWithoutException() {
        assertEquals("unsupported format", analyze("noextension", "data").reason());
        assertEquals("unsupported format", analyze("", "data").reason());
        assertEquals(FileResult.Status.skipped,
                service.analyze(null, bytes("data"), AnalysisOptions.defaults()).status());
    }

    @Test
    void emptyFileIsSkipped() {
        final FileResult result = service.analyze("x.txt", new byte[0], AnalysisOptions.defaults());

        assertEquals(FileResult.Status.skipped, result.status());
        assertEquals("empty file", result.reason());
        assertEquals(ReasonCode.EMPTY_FILE, result.reasonCode());
        assertNull(result.level());
    }

    @Test
    void whitespaceOnlyFileIsSkipped() {
        final FileResult result = analyze("x.txt", "  \n\t   \n");

        assertEquals(FileResult.Status.skipped, result.status());
        assertEquals("no readable text", result.reason());
        assertEquals(ReasonCode.NO_READABLE_TEXT, result.reasonCode());
        assertNull(result.level());
    }

    @Test
    void fileOverLimitIsSkipped() {
        final AnalysisService small = service(limits(1, 1_000_000, 60, 200));

        final FileResult result = small.analyze("x.txt", new byte[2 * 1024 * 1024],
                AnalysisOptions.defaults());

        assertEquals(FileResult.Status.skipped, result.status());
        assertEquals("file too large", result.reason());
        assertEquals(ReasonCode.FILE_TOO_LARGE, result.reasonCode());
    }

    @Test
    void scanWithoutTextIsSkipped() throws Exception {
        final ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (PDDocument document = new PDDocument()) {
            document.addPage(new PDPage());
            document.save(out);
        }

        final FileResult result = service.analyze("scan.pdf", out.toByteArray(), AnalysisOptions.defaults());

        assertEquals(FileResult.Status.skipped, result.status());
        assertEquals("no readable text", result.reason());
        assertEquals(ReasonCode.NO_READABLE_TEXT, result.reasonCode());
        assertNull(result.level());
    }

    @Test
    void corruptPdfIsSkippedNotAnException() {
        final FileResult result = service.analyze("bad.pdf", bytes("not a pdf"), AnalysisOptions.defaults());

        assertEquals(FileResult.Status.skipped, result.status());
        assertEquals("corrupted file", result.reason());
        assertEquals(ReasonCode.CORRUPTED_FILE, result.reasonCode());
    }

    @Test
    void docxZipBombIsSkipped() throws Exception {
        final AnalysisService small = service(limits(50, 1_000_000, 60, 1));
        final ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream(out)) {
            zip.putNextEntry(new ZipEntry("word/document.xml"));
            zip.write(new byte[5 * 1024 * 1024]);
            zip.closeEntry();
        }

        final FileResult result = small.analyze("bomb.docx", out.toByteArray(), AnalysisOptions.defaults());

        assertEquals(FileResult.Status.skipped, result.status());
        assertEquals("decompressed size exceeds limit", result.reason());
        assertEquals(ReasonCode.DECOMPRESSED_SIZE_EXCEEDED, result.reasonCode());
    }

    @Test
    void payslipTextGivesHighWithCategories() {
        final FileResult result = analyze("payslip.txt", PAYSLIP);

        assertEquals(FileResult.Status.analyzed, result.status());
        assertEquals(80, result.score());
        assertEquals(Level.HIGH, result.level());
        assertTrue(result.categories().contains(Category.IDENTITY));
        assertTrue(result.categories().contains(Category.FINANCIAL));
        assertEquals(FileResult.DetectorState.ok, result.detectors().get(DetectorName.rules));
        assertEquals(FileResult.DetectorState.skipped, result.detectors().get(DetectorName.ner));
        assertEquals(FileResult.DetectorState.unavailable, result.detectors().get(DetectorName.llm));
        assertEquals(List.of(DetectorName.ner), result.detectorsNotRun());
        assertEquals("Rules-only analysis", result.summary());
        assertFalse(result.truncated());
        assertNotNull(result.timings());
        assertEquals(List.of(new FindingDto(EntityType.FR_NIR, Category.IDENTITY, 1, DetectorName.rules),
                new FindingDto(EntityType.IBAN, Category.FINANCIAL, 1, DetectorName.rules)),
                result.findings());
    }

    @Test
    void textOverLimitIsTruncated() {
        final AnalysisService small = service(limits(50, 100, 60, 200));

        final FileResult result = small.analyze("long.txt", bytes("x".repeat(200) + " IBAN " + IBAN),
                AnalysisOptions.defaults());

        assertEquals(FileResult.Status.analyzed, result.status());
        assertTrue(result.truncated());
        assertEquals(List.of(DetectorName.ner), result.detectorsNotRun());
        assertEquals(1, result.findings().size());
        assertEquals(EntityType.IBAN, result.findings().get(0).type());
        assertEquals(Level.MEDIUM, result.level());
    }

    @Test
    void truncatedWithoutFindingHasNoLevel() {
        final AnalysisService small = service(limits(50, 100, 60, 200));

        final FileResult result = small.analyze("long.txt", bytes("lorem ipsum ".repeat(30)),
                AnalysisOptions.defaults());

        assertEquals(FileResult.Status.analyzed, result.status());
        assertTrue(result.truncated());
        assertNull(result.level());
        assertNull(result.score());
        assertTrue(result.findings().isEmpty());
    }

    @Test
    void cleanTextGivesZeroAndLow() {
        final FileResult result = analyze("spec.txt", "A plain technical document about queues.");

        assertEquals(0, result.score());
        assertEquals(Level.LOW, result.level());
        assertTrue(result.findings().isEmpty());
        assertFalse(result.truncated());
    }

    @Test
    void responseNeverContainsTheValue() throws Exception {
        final FileResult result = analyze("payslip.txt", PAYSLIP);

        final String json = new ObjectMapper().writeValueAsString(result);

        assertFalse(json.contains("FR7630006000011234567890189"));
        assertFalse(json.contains("285057512345623"));
        assertFalse(json.contains("3000"));
        assertFalse(json.contains("123 456"));
        assertTrue(json.contains("\"detectors_not_run\""));
    }

    @Test
    void locationsPointAtThePositionWithoutTheValue() {
        final FileResult result = analyze("payslip.txt", PAYSLIP);

        assertEquals(2, result.locations().size());
        assertEquals(PAYSLIP.indexOf(NIR), result.locations().get(0).start());
        assertEquals(PAYSLIP.indexOf(IBAN), result.locations().get(1).start());
        assertEquals(1, result.locations().get(0).page());
    }

    @Test
    void includeLocationsFalseOmitsLocations() {
        final FileResult result = service.analyze("payslip.txt", bytes(PAYSLIP),
                new AnalysisOptions(Set.of(DetectorName.rules), Set.of(), false));

        assertNull(result.locations());
        assertEquals(2, result.findings().size());
    }

    @Test
    void categoriesFilterKeepsOnlyRequested() {
        final FileResult result = service.analyze("payslip.txt", bytes(PAYSLIP),
                new AnalysisOptions(Set.of(DetectorName.rules), Set.of(Category.FINANCIAL), true));

        assertEquals(List.of(Category.FINANCIAL), result.categories());
        assertEquals(1, result.findings().size());
        assertEquals(EntityType.IBAN, result.findings().get(0).type());
        assertEquals(1, result.locations().size());
        assertEquals(35, result.score());
        assertEquals(Level.MEDIUM, result.level());
    }

    @Test
    void whenNoRequestedDetectorExistsTheFileIsSkipped() {
        final FileResult result = service.analyze("payslip.txt", bytes(PAYSLIP),
                new AnalysisOptions(Set.of(DetectorName.llm), Set.of(), true));

        assertEquals(FileResult.Status.skipped, result.status());
        assertEquals("no requested detector available", result.reason());
        assertEquals(ReasonCode.NO_DETECTOR_AVAILABLE, result.reasonCode());
        assertNull(result.level());
    }

    @Test
    void slowDetectorTimesOutButTheResponseIsStillReturned() {
        final Detector slow = new Detector() {
            @Override
            public DetectorName name() {
                return DetectorName.rules;
            }

            @Override
            public List<Match> detect(final DocumentText text) {
                try {
                    Thread.sleep(30_000);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
                return List.of();
            }
        };
        final AnalysisService quick = service(limits(50, 1_000_000, 1, 200), List.of(slow));

        final FileResult result = quick.analyze("a.txt", bytes("hello"), AnalysisOptions.defaults());

        assertEquals(FileResult.Status.analyzed, result.status());
        assertEquals(FileResult.DetectorState.timeout, result.detectors().get(DetectorName.rules));
        assertNull(result.level());
        assertNull(result.score());
    }

    @Test
    void failingDetectorIsReportedUnavailableNotLow() {
        final Detector broken = new Detector() {
            @Override
            public DetectorName name() {
                return DetectorName.rules;
            }

            @Override
            public List<Match> detect(final DocumentText text) {
                throw new IllegalStateException("boom with secret 285057512345623");
            }
        };

        final FileResult result = service(limits(50, 1_000_000, 60, 200), List.of(broken))
                .analyze("a.txt", bytes("hello"), AnalysisOptions.defaults());

        assertEquals(FileResult.DetectorState.unavailable, result.detectors().get(DetectorName.rules));
        assertNull(result.level());
    }

    @Test
    void unexpectedExtractorFailureGivesErrorWithoutDetails() throws Exception {
        final TextExtractor exploding = new TextExtractor() {
            @Override
            public boolean supports(final String filename) {
                return true;
            }

            @Override
            public DocumentText extract(final byte[] content) throws UnreadableDocumentException {
                throw new IllegalStateException("secret 285057512345623");
            }
        };
        final AnalysisService svc = serviceWith(new ExtractorRegistry(List.of(exploding)),
                limits(50, 1_000_000, 60, 200), List.of(realRules()));

        final FileResult result = svc.analyze("a.txt", bytes("hello"), AnalysisOptions.defaults());

        assertEquals(FileResult.Status.error, result.status());
        assertEquals("internal error", result.reason());
        assertEquals(ReasonCode.INTERNAL_ERROR, result.reasonCode());
        assertNull(result.level());
        assertFalse(new ObjectMapper().writeValueAsString(result).contains("285057512345623"));
    }
}
