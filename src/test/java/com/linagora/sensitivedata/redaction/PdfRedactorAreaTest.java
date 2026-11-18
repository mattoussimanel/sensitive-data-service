package com.linagora.sensitivedata.redaction;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.image.BufferedImage;
import java.io.IOException;
import java.util.List;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.rendering.PDFRenderer;
import org.apache.pdfbox.text.PDFTextStripper;
import org.junit.jupiter.api.Test;

import com.linagora.sensitivedata.domain.AreaMatch;
import com.linagora.sensitivedata.domain.EntityType;
import com.linagora.sensitivedata.extraction.PdfExtractor;
import com.linagora.sensitivedata.testsupport.SignedPdf;

/** The signature field is painted over: the page is rasterised and the area is black. */
class PdfRedactorAreaTest {

    private static final float DPI = 150f;
    private static final PDRectangle BOX = new PDRectangle(100, 100, 200, 60);

    private static List<AreaMatch> areas(final byte[] pdf) throws Exception {
        return new PdfExtractor().extract(pdf).areas();
    }

    private static BufferedImage render(final byte[] pdf) throws IOException {
        try (PDDocument document = Loader.loadPDF(pdf)) {
            return new PDFRenderer(document).renderImageWithDPI(0, DPI);
        }
    }

    private static int pixel(final byte[] pdf, final float xPoints, final float yPointsFromTop) throws IOException {
        final float scale = DPI / 72f;
        return render(pdf).getRGB((int) (xPoints * scale), (int) (yPointsFromTop * scale)) & 0xFFFFFF;
    }

    private static String text(final byte[] pdf) throws IOException {
        try (PDDocument document = Loader.loadPDF(pdf)) {
            return new PDFTextStripper().getText(document);
        }
    }

    @Test
    void theAreaOfTheSignatureBecomesBlack() throws Exception {
        final byte[] source = SignedPdf.withSignatureField(BOX, true);
        final AreaMatch area = areas(source).get(0);

        final byte[] redacted = PdfRedactor.redact(source, List.of(), List.of(area), RedactionStyle.black);

        final float centreX = area.x() + area.width() / 2;
        final float centreY = area.y() + area.height() / 2;
        assertEquals(0x000000, pixel(redacted, centreX, centreY));
        // Just outside the area (beyond the padding) the page is still white.
        assertEquals(0xFFFFFF, pixel(redacted, area.x() + area.width() + 20, centreY));
    }

    @Test
    void aSignaturePictureNextToTheWordIsPaintedOverToo() throws Exception {
        final byte[] source = SignedPdf.withLabelAndImage("Signature :", 50, 600, new PDRectangle(50, 520, 150, 50));
        final AreaMatch area = areas(source).get(0);
        final float centreX = area.x() + area.width() / 2;
        final float centreY = area.y() + area.height() / 2;
        assertEquals(0xC8C8C8, pixel(source, centreX, centreY), "the picture is light grey before redaction");

        final byte[] redacted = PdfRedactor.redact(source, List.of(), List.of(area), RedactionStyle.black);

        assertEquals(0x000000, pixel(redacted, centreX, centreY));
    }

    @Test
    void aPageWithOnlyASignatureIsRasterisedSoItsTextLayerIsGone() throws Exception {
        final byte[] source = SignedPdf.withSignatureField(BOX, true);
        assertTrue(text(source).contains("Contrat"));

        final byte[] redacted = PdfRedactor.redact(source, List.of(), areas(source), RedactionStyle.black);

        assertFalse(text(redacted).contains("Contrat"), "the page is replaced by an image");
    }

    @Test
    void withoutAnyAreaOrMatchThePageKeepsItsText() throws Exception {
        final byte[] source = SignedPdf.withSignatureField(BOX, true);

        final byte[] redacted = PdfRedactor.redact(source, List.of(), List.of(), RedactionStyle.black);

        assertTrue(text(redacted).contains("Contrat"));
    }

    @Test
    void theLabelStyleNamesTheArea() throws Exception {
        final byte[] source = SignedPdf.withSignatureField(BOX, true);

        final byte[] redacted = PdfRedactor.redact(source, List.of(), areas(source), RedactionStyle.label);

        assertTrue(text(redacted).contains("[SIGNATURE]"), "the type is written on the painted area");
        assertFalse(text(redacted).contains("Contrat"));
    }

    @Test
    void anAreaOnAPageThatDoesNotExistIsRefused() throws Exception {
        final byte[] source = SignedPdf.withSignatureField(BOX, true);
        final AreaMatch wrongPage = new AreaMatch(EntityType.SIGNATURE, 2, 10, 10, 50, 20);

        assertThrows(RedactionRefusedException.class,
                () -> PdfRedactor.redact(source, List.of(), List.of(wrongPage), RedactionStyle.black));
    }
}
