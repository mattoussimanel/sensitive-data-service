package com.linagora.sensitivedata.extraction;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.interactive.annotation.PDAnnotation;
import org.apache.pdfbox.pdmodel.interactive.annotation.PDAnnotationWidget;
import org.apache.pdfbox.pdmodel.interactive.form.PDAcroForm;
import org.apache.pdfbox.pdmodel.interactive.form.PDField;
import org.apache.pdfbox.pdmodel.interactive.form.PDSignatureField;

import com.linagora.sensitivedata.domain.AreaMatch;
import com.linagora.sensitivedata.domain.EntityType;

/**
 * The signed signature fields of a PDF form, with their area on the page.
 *
 * <p>An empty field (a box to sign later) holds nothing and is ignored, and so is a signature
 * without a visible area (an invisible digital signature has nothing to paint over).
 */
final class PdfSignatureFields {

    private PdfSignatureFields() {
    }

    /** A malformed form never makes the extraction fail: its signatures are simply not reported. */
    static List<AreaMatch> read(final PDDocument document) {
        final List<AreaMatch> areas = new ArrayList<>();
        try {
            final PDAcroForm form = document.getDocumentCatalog().getAcroForm();
            if (form == null) {
                return areas;
            }
            for (final PDField field : form.getFieldTree()) {
                if (field instanceof PDSignatureField signature && signature.getSignature() != null) {
                    for (final PDAnnotationWidget widget : signature.getWidgets()) {
                        area(document, widget).ifPresent(areas::add);
                    }
                }
            }
        } catch (IOException | RuntimeException e) {
            return List.of();
        }
        return areas;
    }

    private static Optional<AreaMatch> area(final PDDocument document, final PDAnnotationWidget widget)
            throws IOException {
        final PDRectangle rect = widget.getRectangle();
        if (rect == null || rect.getWidth() <= 0 || rect.getHeight() <= 0) {
            return Optional.empty();
        }
        final int index = pageIndex(document, widget);
        if (index < 0) {
            return Optional.empty();
        }
        final PDRectangle crop = document.getPage(index).getCropBox();
        // PDF coordinates start at the bottom-left corner; the service uses the top-left corner.
        return Optional.of(new AreaMatch(EntityType.SIGNATURE, index + 1,
                rect.getLowerLeftX() - crop.getLowerLeftX(), crop.getUpperRightY() - rect.getUpperRightY(),
                rect.getWidth(), rect.getHeight()));
    }

    /** The page of the widget: its /P entry, or the page whose annotations list it. */
    private static int pageIndex(final PDDocument document, final PDAnnotationWidget widget) throws IOException {
        final PDPage declared = widget.getPage();
        if (declared != null) {
            return document.getPages().indexOf(declared);
        }
        for (int i = 0; i < document.getNumberOfPages(); i++) {
            for (final PDAnnotation annotation : document.getPage(i).getAnnotations()) {
                if (annotation.getCOSObject() == widget.getCOSObject()) {
                    return i;
                }
            }
        }
        return -1;
    }
}
