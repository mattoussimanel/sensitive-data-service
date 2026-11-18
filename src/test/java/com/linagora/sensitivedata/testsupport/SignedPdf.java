package com.linagora.sensitivedata.testsupport;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;

import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.apache.pdfbox.pdmodel.graphics.image.LosslessFactory;
import org.apache.pdfbox.pdmodel.interactive.annotation.PDAnnotationWidget;
import org.apache.pdfbox.pdmodel.interactive.digitalsignature.PDSignature;
import org.apache.pdfbox.pdmodel.interactive.form.PDAcroForm;
import org.apache.pdfbox.pdmodel.interactive.form.PDSignatureField;

/**
 * Fictitious PDF documents for the signature tests: one A4 page of text, with or without a
 * signature field, and with or without a word written at a place and an image drawn at another.
 * Every rectangle is in PDF coordinates (from the bottom-left corner of the page).
 */
public final class SignedPdf {

    /** The text written on the page, so a test can check it is gone after redaction. */
    public static final String TEXT = "Contrat de prestation de service";

    private SignedPdf() {
    }

    /** A page of text with no form at all. */
    public static byte[] plain() throws IOException {
        return build(null, 0, 0, null, null, false);
    }

    /** A page of text with a signature field at {@code rect}. */
    public static byte[] withSignatureField(final PDRectangle rect, final boolean signed) throws IOException {
        return build(null, 0, 0, null, rect, signed);
    }

    /**
     * A page of text, a {@code label} written with its baseline at (labelX, labelY) (none if null)
     * and a light grey picture drawn in {@code image} (none if null).
     */
    public static byte[] withLabelAndImage(final String label, final float labelX, final float labelY,
            final PDRectangle image) throws IOException {
        return build(label, labelX, labelY, image, null, false);
    }

    /** The same, with a signed signature field as well. */
    public static byte[] withLabelImageAndField(final String label, final float labelX, final float labelY,
            final PDRectangle image, final PDRectangle field) throws IOException {
        return build(label, labelX, labelY, image, field, true);
    }

    private static byte[] build(final String label, final float labelX, final float labelY,
            final PDRectangle image, final PDRectangle fieldRect, final boolean signed) throws IOException {
        try (PDDocument document = new PDDocument()) {
            final PDPage page = new PDPage(PDRectangle.A4);
            document.addPage(page);
            try (PDPageContentStream content = new PDPageContentStream(document, page)) {
                final PDType1Font font = new PDType1Font(Standard14Fonts.FontName.HELVETICA);
                write(content, font, TEXT, 50, 780);
                if (label != null) {
                    write(content, font, label, labelX, labelY);
                }
                if (image != null) {
                    content.drawImage(LosslessFactory.createFromImage(document, grey(image)), image.getLowerLeftX(),
                            image.getLowerLeftY(), image.getWidth(), image.getHeight());
                }
            }
            if (fieldRect != null) {
                addField(document, page, fieldRect, signed);
            }
            final ByteArrayOutputStream out = new ByteArrayOutputStream();
            document.save(out);
            return out.toByteArray();
        }
    }

    private static void write(final PDPageContentStream content, final PDType1Font font, final String text,
            final float x, final float y) throws IOException {
        content.beginText();
        content.setFont(font, 14);
        content.newLineAtOffset(x, y);
        content.showText(text);
        content.endText();
    }

    /** A plain light grey picture: never black, so a black area after redaction is the redaction. */
    private static BufferedImage grey(final PDRectangle size) {
        final BufferedImage picture = new BufferedImage(Math.max(1, Math.round(size.getWidth())),
                Math.max(1, Math.round(size.getHeight())), BufferedImage.TYPE_INT_RGB);
        final Graphics2D graphics = picture.createGraphics();
        graphics.setColor(new Color(200, 200, 200));
        graphics.fillRect(0, 0, picture.getWidth(), picture.getHeight());
        graphics.dispose();
        return picture;
    }

    private static void addField(final PDDocument document, final PDPage page, final PDRectangle rect,
            final boolean signed) throws IOException {
        final PDAcroForm form = new PDAcroForm(document);
        document.getDocumentCatalog().setAcroForm(form);
        final PDSignatureField field = new PDSignatureField(form);
        field.setPartialName("signature1");
        final PDAnnotationWidget widget = field.getWidgets().get(0);
        widget.setRectangle(rect);
        widget.setPage(page);
        page.getAnnotations().add(widget);
        form.getFields().add(field);
        if (signed) {
            final PDSignature signature = new PDSignature();
            signature.setFilter(PDSignature.FILTER_ADOBE_PPKLITE);
            signature.setSubFilter(PDSignature.SUBFILTER_ADBE_PKCS7_DETACHED);
            signature.setName("Alice Test");
            field.setValue(signature);
        }
    }
}
