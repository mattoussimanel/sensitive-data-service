package com.linagora.sensitivedata.analysis;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Map;
import java.util.Set;

import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.junit.jupiter.api.Test;

import com.linagora.sensitivedata.api.dto.FileResult;
import com.linagora.sensitivedata.api.dto.FindingDto;
import com.linagora.sensitivedata.config.LimitsProperties;
import com.linagora.sensitivedata.config.LlmProperties;
import com.linagora.sensitivedata.config.ScoringProperties;
import com.linagora.sensitivedata.detection.llm.LlmDetector;
import com.linagora.sensitivedata.detection.rules.IbanRule;
import com.linagora.sensitivedata.detection.rules.RulesDetector;
import com.linagora.sensitivedata.domain.Category;
import com.linagora.sensitivedata.domain.DetectorName;
import com.linagora.sensitivedata.domain.EntityType;
import com.linagora.sensitivedata.domain.Level;
import com.linagora.sensitivedata.extraction.ExtractorRegistry;
import com.linagora.sensitivedata.extraction.PdfExtractor;
import com.linagora.sensitivedata.scoring.ScoreCalculator;
import com.linagora.sensitivedata.testsupport.SignedPdf;

/** A signed signature field of a PDF is a finding of the rules, scored and counted like any other. */
class SignatureAnalysisTest {

    private static final PDRectangle BOX = new PDRectangle(100, 100, 200, 60);

    private final AnalysisService service = new AnalysisService(
            new ExtractorRegistry(List.of(new PdfExtractor())),
            List.of(new RulesDetector(List.of(new IbanRule()))),
            new ScoreCalculator(new ScoringProperties(Map.of("SIGNATURE", 20, "IBAN", 35), 30, 70, 0.10, 10)),
            new LimitsProperties(50, 1_000_000, 60, 200),
            new LlmDetector(new LlmProperties("", "", "m", 5, 2000)));

    private static final AnalysisOptions RULES = new AnalysisOptions(Set.of(DetectorName.rules), Set.of(), true);

    @Test
    void aSignedFieldIsAFindingOfTheRulesAndScoresTwenty() throws Exception {
        final FileResult result = service.analyze("contract.pdf", SignedPdf.withSignatureField(BOX, true), RULES);

        assertEquals(FileResult.Status.analyzed, result.status());
        assertEquals(List.of(new FindingDto(EntityType.SIGNATURE, Category.IDENTITY, 1, DetectorName.rules)),
                result.findings());
        assertEquals(20, result.score());
        assertEquals(Level.LOW, result.level());
        assertTrue(result.categories().contains(Category.IDENTITY));
    }

    @Test
    void aPictureNextToTheWordSignatureIsAFindingToo() throws Exception {
        final byte[] pdf = SignedPdf.withLabelAndImage("Signature :", 50, 600, new PDRectangle(50, 520, 150, 50));

        final FileResult result = service.analyze("contract.pdf", pdf, RULES);

        assertEquals(List.of(new FindingDto(EntityType.SIGNATURE, Category.IDENTITY, 1, DetectorName.rules)),
                result.findings());
        assertEquals(20, result.score());
    }

    @Test
    void aLogoFarFromTheWordIsNotAFinding() throws Exception {
        final byte[] pdf = SignedPdf.withLabelAndImage("Signature :", 50, 600, new PDRectangle(50, 300, 150, 50));

        assertTrue(service.analyze("contract.pdf", pdf, RULES).findings().isEmpty());
    }

    @Test
    void anAreaHasNoTextLocationInTheAnswer() throws Exception {
        final FileResult result = service.analyze("contract.pdf", SignedPdf.withSignatureField(BOX, true), RULES);

        assertTrue(result.locations().isEmpty(), "locations are positions in the text: a signature has none");
    }

    @Test
    void theOutcomeKeepsTheAreaForTheRedaction() throws Exception {
        final AnalysisService.Outcome outcome = service.analyzeWithMatches("contract.pdf",
                SignedPdf.withSignatureField(BOX, true), RULES);

        assertEquals(1, outcome.areas().size());
        assertEquals(EntityType.SIGNATURE, outcome.areas().get(0).type());
        assertTrue(outcome.matches().isEmpty());
    }

    @Test
    void anEmptyFieldIsNotAFinding() throws Exception {
        final FileResult result = service.analyze("contract.pdf", SignedPdf.withSignatureField(BOX, false), RULES);

        assertTrue(result.findings().isEmpty());
        assertEquals(0, result.score());
    }

    @Test
    void aRequestedCategoryThatExcludesIdentityHidesTheSignature() throws Exception {
        final AnalysisOptions financialOnly = new AnalysisOptions(Set.of(DetectorName.rules),
                Set.of(Category.FINANCIAL), true);

        final AnalysisService.Outcome outcome = service.analyzeWithMatches("contract.pdf",
                SignedPdf.withSignatureField(BOX, true), financialOnly);

        assertTrue(outcome.result().findings().isEmpty());
        assertTrue(outcome.areas().isEmpty());
    }

    @Test
    void aDocumentWithoutAFormIsUnchanged() throws Exception {
        final FileResult result = service.analyze("plain.pdf", SignedPdf.plain(), RULES);

        assertTrue(result.findings().isEmpty());
        assertEquals(Level.LOW, result.level());
    }
}
