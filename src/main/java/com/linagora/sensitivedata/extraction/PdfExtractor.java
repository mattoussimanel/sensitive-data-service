package com.linagora.sensitivedata.extraction;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.encryption.InvalidPasswordException;
import org.apache.pdfbox.text.PDFTextStripper;
import org.springframework.stereotype.Component;

import com.linagora.sensitivedata.domain.AreaMatch;
import com.linagora.sensitivedata.domain.DocumentText;
import com.linagora.sensitivedata.domain.PageText;
import com.linagora.sensitivedata.domain.ReasonCode;

@Component
public class PdfExtractor implements TextExtractor {

    @Override
    public boolean supports(final String filename) {
        return filename != null && filename.toLowerCase(Locale.ROOT).endsWith(".pdf");
    }

    @Override
    public DocumentText extract(final byte[] content) throws UnreadableDocumentException {
        final List<PageText> pages = new ArrayList<>();
        boolean hasText = false;
        List<AreaMatch> areas = List.of();
        try (PDDocument document = Loader.loadPDF(content)) {
            final PDFTextStripper stripper = new PDFTextStripper();
            stripper.setSortByPosition(true);
            for (int number = 1; number <= document.getNumberOfPages(); number++) {
                stripper.setStartPage(number);
                stripper.setEndPage(number);
                final String text = stripper.getText(document);
                if (!Texts.isBlank(text)) {
                    hasText = true;
                }
                pages.add(new PageText(number, text));
            }
            final List<AreaMatch> fields = PdfSignatureFields.read(document);
            areas = new ArrayList<>(fields);
            areas.addAll(PdfSignatureImages.read(document, fields));
        } catch (InvalidPasswordException e) {
            throw new UnreadableDocumentException(ReasonCode.PASSWORD_PROTECTED);
        } catch (IOException | RuntimeException e) {
            throw new UnreadableDocumentException(ReasonCode.CORRUPTED_FILE);
        }
        if (!hasText) {
            // Scan or empty PDF: never reported as "no sensitive data".
            throw new UnreadableDocumentException(ReasonCode.NO_READABLE_TEXT);
        }
        return new DocumentText(pages, areas);
    }
}
