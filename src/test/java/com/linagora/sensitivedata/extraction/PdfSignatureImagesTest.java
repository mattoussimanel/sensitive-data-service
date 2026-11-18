package com.linagora.sensitivedata.extraction;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import com.linagora.sensitivedata.domain.AreaMatch;
import com.linagora.sensitivedata.domain.EntityType;
import com.linagora.sensitivedata.testsupport.SignedPdf;

/**
 * A small picture next to a word such as "Signature" is taken for a handwritten signature. It is a
 * heuristic: these tests state what it accepts and, as important, what it must leave alone.
 */
class PdfSignatureImagesTest {

    private final PdfExtractor extractor = new PdfExtractor();

    /** The word is written with its baseline 600 points above the bottom of the page. */
    private static final float LABEL_X = 50;
    private static final float LABEL_Y = 600;

    private List<AreaMatch> areas(final String label, final PDRectangle image) throws Exception {
        return extractor.extract(SignedPdf.withLabelAndImage(label, LABEL_X, LABEL_Y, image)).areas();
    }

    @Test
    void aPictureJustBelowTheWordIsASignatureAndKeepsItsArea() throws Exception {
        // Below the word: bottom edge at 520 points, top edge at 570, from the bottom of the page.
        final List<AreaMatch> areas = areas("Signature :", new PDRectangle(50, 520, 150, 50));

        assertEquals(1, areas.size());
        final AreaMatch area = areas.get(0);
        assertEquals(EntityType.SIGNATURE, area.type());
        assertEquals(1, area.page());
        assertEquals(50f, area.x(), 0.5f);
        assertEquals(PDRectangle.A4.getHeight() - 570f, area.y(), 0.5f);
        assertEquals(150f, area.width(), 0.5f);
        assertEquals(50f, area.height(), 0.5f);
    }

    @Test
    void aPictureOnTheRightOfTheWordIsASignature() throws Exception {
        assertEquals(1, areas("Signature :", new PDRectangle(200, 585, 120, 40)).size());
    }

    @ParameterizedTest
    @ValueSource(strings = {"Lu et approuvé", "Bon pour accord", "signé", "Signed by"})
    void theUsualWordsOfASignatureBlockAreRecognised(final String label) throws Exception {
        assertEquals(1, areas(label, new PDRectangle(50, 520, 150, 50)).size(), label);
    }

    @Test
    void aPictureFarFromTheWordIsALogoNotASignature() throws Exception {
        assertTrue(areas("Signature :", new PDRectangle(50, 300, 150, 50)).isEmpty());
    }

    @Test
    void aBigPictureRightBelowTheWordIsNotASignature() throws Exception {
        assertTrue(areas("Signature :", new PDRectangle(50, 380, 400, 200)).isEmpty());
    }

    @Test
    void aTinyPictureIsIgnored() throws Exception {
        assertTrue(areas("Signature :", new PDRectangle(50, 560, 10, 5)).isEmpty());
    }

    @Test
    void aPictureAboveTheWordIsNotItsSignature() throws Exception {
        assertTrue(areas("Signature :", new PDRectangle(50, 700, 150, 50)).isEmpty());
    }

    @Test
    void theWordWithoutAnyPictureFindsNothing() throws Exception {
        assertTrue(areas("Signature :", null).isEmpty());
    }

    @Test
    void aPictureWithoutTheWordFindsNothing() throws Exception {
        assertTrue(areas(null, new PDRectangle(50, 520, 150, 50)).isEmpty());
        assertTrue(areas("Adresse de livraison", new PDRectangle(50, 520, 150, 50)).isEmpty());
    }

    @Test
    void aPictureInsideASignedFieldIsNotCountedTwice() throws Exception {
        final byte[] pdf = SignedPdf.withLabelImageAndField("Signature :", LABEL_X, LABEL_Y,
                new PDRectangle(50, 520, 150, 50), new PDRectangle(45, 515, 160, 60));

        final List<AreaMatch> areas = extractor.extract(pdf).areas();

        assertEquals(1, areas.size(), "the field and the picture are one signature");
    }

    @Test
    void theTextIsStillExtracted() throws Exception {
        final byte[] pdf = SignedPdf.withLabelAndImage("Signature :", LABEL_X, LABEL_Y,
                new PDRectangle(50, 520, 150, 50));

        assertTrue(extractor.extract(pdf).pages().get(0).text().contains("Signature"));
    }
}
