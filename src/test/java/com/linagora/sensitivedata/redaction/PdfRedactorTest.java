package com.linagora.sensitivedata.redaction;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.apache.pdfbox.rendering.PDFRenderer;
import org.apache.pdfbox.text.PDFTextStripper;
import org.junit.jupiter.api.Test;

import com.linagora.sensitivedata.domain.EntityType;
import com.linagora.sensitivedata.domain.Match;
import com.linagora.sensitivedata.extraction.PdfLayout;

class PdfRedactorTest {

    private static final String IBAN = "FR76 3000 6000 0112 3456 7890 189";

    private static byte[] pdf(final int rotation, final List<String>... pages) throws IOException {
        try (PDDocument document = new PDDocument()) {
            final PDType1Font font = new PDType1Font(Standard14Fonts.FontName.HELVETICA);
            for (final List<String> lines : pages) {
                final PDPage page = new PDPage();
                page.setRotation(rotation);
                document.addPage(page);
                try (PDPageContentStream content = new PDPageContentStream(document, page)) {
                    content.beginText();
                    content.setFont(font, 14);
                    content.setLeading(20);
                    content.newLineAtOffset(50, 700);
                    for (final String line : lines) {
                        content.showText(line);
                        content.newLine();
                    }
                    content.endText();
                }
            }
            final ByteArrayOutputStream out = new ByteArrayOutputStream();
            document.save(out);
            return out.toByteArray();
        }
    }

    @SafeVarargs
    private static byte[] pdf(final List<String>... pages) throws IOException {
        return pdf(0, pages);
    }

    private static String text(final byte[] pdf, final int page) throws IOException {
        try (PDDocument document = Loader.loadPDF(pdf)) {
            final PDFTextStripper stripper = new PDFTextStripper();
            stripper.setStartPage(page);
            stripper.setEndPage(page);
            return stripper.getText(document);
        }
    }

    private static int pages(final byte[] pdf) throws IOException {
        try (PDDocument document = Loader.loadPDF(pdf)) {
            return document.getNumberOfPages();
        }
    }

    /** A match over the first occurrence of {@code value} on the given page. */
    private static Match match(final byte[] pdf, final int page, final String value, final EntityType type)
            throws IOException {
        final String pageText = PdfLayout.read(pdf).get(page - 1).text();
        final int start = pageText.indexOf(value);
        assertTrue(start >= 0, "test value not found in the page text");
        return new Match(type, page, start, start + value.length(), 1.0);
    }

    private static BufferedImage render(final byte[] pdf, final int page) throws IOException {
        try (PDDocument document = Loader.loadPDF(pdf)) {
            return new PDFRenderer(document).renderImageWithDPI(page - 1, 150);
        }
    }

    /** RGB of the pixel at the centre of the character box {@code index} of the page text. */
    private static int pixelAtCentre(final byte[] source, final byte[] redacted, final int page, final int index)
            throws IOException {
        final float[] box = PdfLayout.read(source).get(page - 1).boxes().get(index);
        final float scale = 150f / 72f;
        return render(redacted, page).getRGB((int) ((box[0] + box[2] / 2) * scale),
                (int) ((box[1] + box[3] / 2) * scale)) & 0xFFFFFF;
    }

    @Test
    void theRedactedValueCanNoLongerBeExtracted() throws Exception {
        final byte[] source = pdf(List.of("Reglement IBAN " + IBAN, "Merci"));

        final byte[] redacted = PdfRedactor.redact(source,
                List.of(match(source, 1, IBAN, EntityType.IBAN)), RedactionStyle.black);

        assertFalse(text(redacted, 1).contains("FR76"));
        assertFalse(text(redacted, 1).contains("7890"));
        assertEquals(1, pages(redacted));
    }

    @Test
    void aPageWithoutMatchKeepsItsTextAndOnlyTheMatchedPageIsRasterised() throws Exception {
        final byte[] source = pdf(List.of("Public page text"), List.of("Secret IBAN " + IBAN));

        final byte[] redacted = PdfRedactor.redact(source,
                List.of(match(source, 2, IBAN, EntityType.IBAN)), RedactionStyle.black);

        assertEquals(2, pages(redacted));
        assertTrue(text(redacted, 1).contains("Public page text"));
        assertFalse(text(redacted, 2).contains("FR76"));
        assertFalse(text(redacted, 2).contains("Secret"), "the whole text layer of a redacted page is gone");
    }

    @Test
    void theMatchedAreaIsBlackWithTheBlackStyle() throws Exception {
        final byte[] source = pdf(List.of("Reglement IBAN " + IBAN));
        final Match match = match(source, 1, IBAN, EntityType.IBAN);

        final byte[] redacted = PdfRedactor.redact(source, List.of(match), RedactionStyle.black);

        assertEquals(0x000000, pixelAtCentre(source, redacted, 1, match.start() + 3));
        assertEquals(0x000000, pixelAtCentre(source, redacted, 1, match.end() - 3));
    }

    @Test
    void theLabelStyleLeavesAVisibleNonWhiteAreaAndTheTypeName() throws Exception {
        final byte[] source = pdf(List.of("Reglement IBAN " + IBAN));
        final Match match = match(source, 1, IBAN, EntityType.IBAN);

        final byte[] redacted = PdfRedactor.redact(source, List.of(match), RedactionStyle.label);

        final float[] box = PdfLayout.read(source).get(0).boxes().get(match.start());
        final int pixel = render(redacted, 1).getRGB((int) ((box[0] + 1) * 150f / 72f),
                (int) ((box[1] + box[3] / 2) * 150f / 72f)) & 0xFFFFFF;
        assertTrue(pixel != 0xFFFFFF, "the area is not white");
        assertTrue(text(redacted, 1).contains("[IBAN]"), "the label is drawn as text");
        assertFalse(text(redacted, 1).contains("FR76"));
    }

    @Test
    void aMatchOverTwoLinesIsCoveredOnBothLines() throws Exception {
        final byte[] source = pdf(List.of("Name Camille", "Moreau lives here"));
        final String pageText = PdfLayout.read(source).get(0).text();
        final int start = pageText.indexOf("Camille");
        final int end = pageText.indexOf("Moreau") + "Moreau".length();
        final Match match = new Match(EntityType.PERSON, 1, start, end, 1.0);

        final byte[] redacted = PdfRedactor.redact(source, List.of(match), RedactionStyle.black);

        assertEquals(0x000000, pixelAtCentre(source, redacted, 1, start + 2));
        assertEquals(0x000000, pixelAtCentre(source, redacted, 1, end - 2));
    }

    @Test
    void noMatchLeavesTheTextUntouched() throws Exception {
        final byte[] source = pdf(List.of("Nothing to hide"));

        final byte[] redacted = PdfRedactor.redact(source, List.of(), RedactionStyle.black);

        assertTrue(text(redacted, 1).contains("Nothing to hide"));
    }

    @Test
    void aRotatedPageThatNeedsRedactionIsRefused() throws Exception {
        final byte[] source = pdf(90, List.of("Reglement IBAN " + IBAN));
        final Match match = match(source, 1, IBAN, EntityType.IBAN);

        final RedactionRefusedException e = assertThrows(RedactionRefusedException.class,
                () -> PdfRedactor.redact(source, List.of(match), RedactionStyle.black));

        assertEquals("rotated page", e.getMessage());
    }

    @Test
    void aMatchOutsideThePageTextIsRefused() throws Exception {
        final byte[] source = pdf(List.of("Short"));
        final List<Match> wrongPage = new ArrayList<>(List.of(new Match(EntityType.IBAN, 3, 0, 4, 1.0)));
        final List<Match> wrongRange = new ArrayList<>(List.of(new Match(EntityType.IBAN, 1, 0, 999, 1.0)));

        assertThrows(RedactionRefusedException.class,
                () -> PdfRedactor.redact(source, wrongPage, RedactionStyle.black));
        assertThrows(RedactionRefusedException.class,
                () -> PdfRedactor.redact(source, wrongRange, RedactionStyle.black));
    }

    @Test
    void theTestSetPayslipIsRedactedForItsNirAndIban() throws Exception {
        final byte[] source;
        try (InputStream in = PdfRedactorTest.class.getClassLoader().getResourceAsStream("testset/payslip.pdf")) {
            source = in.readAllBytes();
        }
        final List<Match> matches = List.of(
                match(source, 1, "2 85 05 75 123 456 23", EntityType.FR_NIR),
                match(source, 1, "FR76 3000 6000 0112 3456 7890 189", EntityType.IBAN));

        final byte[] redacted = PdfRedactor.redact(source, matches, RedactionStyle.black);

        assertFalse(text(redacted, 1).contains("123 456"));
        assertFalse(text(redacted, 1).contains("FR76"));
    }
}
