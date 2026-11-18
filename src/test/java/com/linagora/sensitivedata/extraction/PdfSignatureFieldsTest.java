package com.linagora.sensitivedata.extraction;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.junit.jupiter.api.Test;

import com.linagora.sensitivedata.domain.AreaMatch;
import com.linagora.sensitivedata.domain.EntityType;
import com.linagora.sensitivedata.testsupport.SignedPdf;

class PdfSignatureFieldsTest {

    private final PdfExtractor extractor = new PdfExtractor();

    private List<AreaMatch> areas(final byte[] pdf) throws Exception {
        return extractor.extract(pdf).areas();
    }

    @Test
    void aSignedFieldIsReportedWithItsAreaMeasuredFromTheTopLeftCorner() throws Exception {
        // PDF coordinates start at the bottom-left corner: this box is 100 points from the left
        // and from the bottom, so its top edge is 160 points above the bottom of the page.
        final byte[] pdf = SignedPdf.withSignatureField(new PDRectangle(100, 100, 200, 60), true);

        final List<AreaMatch> areas = areas(pdf);

        assertEquals(1, areas.size());
        final AreaMatch area = areas.get(0);
        assertEquals(EntityType.SIGNATURE, area.type());
        assertEquals(1, area.page());
        assertEquals(100f, area.x(), 0.01f);
        assertEquals(PDRectangle.A4.getHeight() - 160f, area.y(), 0.01f);
        assertEquals(200f, area.width(), 0.01f);
        assertEquals(60f, area.height(), 0.01f);
    }

    @Test
    void anEmptyFieldToSignLaterHoldsNothingAndIsIgnored() throws Exception {
        assertTrue(areas(SignedPdf.withSignatureField(new PDRectangle(100, 100, 200, 60), false)).isEmpty());
    }

    @Test
    void aSignatureWithoutAVisibleAreaIsIgnored() throws Exception {
        assertTrue(areas(SignedPdf.withSignatureField(new PDRectangle(0, 0, 0, 0), true)).isEmpty());
    }

    @Test
    void aPdfWithoutAFormHasNoArea() throws Exception {
        assertTrue(areas(SignedPdf.plain()).isEmpty());
    }

    @Test
    void theTextIsStillExtractedFromASignedDocument() throws Exception {
        final byte[] pdf = SignedPdf.withSignatureField(new PDRectangle(100, 100, 200, 60), true);

        assertTrue(extractor.extract(pdf).pages().get(0).text().contains(SignedPdf.TEXT));
    }
}
