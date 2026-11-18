package com.linagora.sensitivedata.testsupport;

import java.io.ByteArrayOutputStream;
import java.io.IOException;

import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.apache.pdfbox.pdmodel.interactive.annotation.PDAnnotationWidget;
import org.apache.pdfbox.pdmodel.interactive.digitalsignature.PDSignature;
import org.apache.pdfbox.pdmodel.interactive.form.PDAcroForm;
import org.apache.pdfbox.pdmodel.interactive.form.PDSignatureField;

/** Fictitious PDF documents for the signature tests: one A4 page of text, with or without a signature field. */
public final class SignedPdf {

    /** The text written on the page, so a test can check it is gone after redaction. */
    public static final String TEXT = "Contrat de prestation de service";

    private SignedPdf() {
    }

    /** A page of text with no form at all. */
    public static byte[] plain() throws IOException {
        return build(false, null, false);
    }

    /** A page of text with a signature field at {@code rect} (PDF coordinates: from the bottom-left corner). */
    public static byte[] withSignatureField(final PDRectangle rect, final boolean signed) throws IOException {
        return build(true, rect, signed);
    }

    private static byte[] build(final boolean withField, final PDRectangle rect, final boolean signed)
            throws IOException {
        try (PDDocument document = new PDDocument()) {
            final PDPage page = new PDPage(PDRectangle.A4);
            document.addPage(page);
            try (PDPageContentStream content = new PDPageContentStream(document, page)) {
                content.beginText();
                content.setFont(new PDType1Font(Standard14Fonts.FontName.HELVETICA), 14);
                content.newLineAtOffset(50, 780);
                content.showText(TEXT);
                content.endText();
            }
            if (withField) {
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
            final ByteArrayOutputStream out = new ByteArrayOutputStream();
            document.save(out);
            return out.toByteArray();
        }
    }
}
