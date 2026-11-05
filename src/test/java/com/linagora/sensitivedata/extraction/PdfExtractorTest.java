package com.linagora.sensitivedata.extraction;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayOutputStream;

import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.encryption.AccessPermission;
import org.apache.pdfbox.pdmodel.encryption.StandardProtectionPolicy;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.junit.jupiter.api.Test;

import com.linagora.sensitivedata.domain.DocumentText;

class PdfExtractorTest {

    private static PDDocument documentWithPages(final String... words) throws Exception {
        final PDDocument document = new PDDocument();
        for (final String word : words) {
            final PDPage page = new PDPage();
            document.addPage(page);
            if (word != null) {
                try (PDPageContentStream content = new PDPageContentStream(document, page)) {
                    content.beginText();
                    content.setFont(new PDType1Font(Standard14Fonts.FontName.HELVETICA), 12);
                    content.newLineAtOffset(50, 700);
                    content.showText(word);
                    content.endText();
                }
            }
        }
        return document;
    }

    private static byte[] toBytes(final PDDocument document) throws Exception {
        final ByteArrayOutputStream out = new ByteArrayOutputStream();
        document.save(out);
        document.close();
        return out.toByteArray();
    }

    @Test
    void extractsOnePagePerPdfPage() throws Exception {
        final byte[] pdf = toBytes(documentWithPages("alpha", "bravo"));

        final DocumentText text = new PdfExtractor().extract(pdf);

        assertEquals(2, text.pages().size());
        assertEquals(1, text.pages().get(0).number());
        assertTrue(text.pages().get(0).text().contains("alpha"));
        assertEquals(2, text.pages().get(1).number());
        assertTrue(text.pages().get(1).text().contains("bravo"));
    }

    @Test
    void pdfWithoutTextThrowsNoReadableText() throws Exception {
        final byte[] pdf = toBytes(documentWithPages((String) null));

        final UnreadableDocumentException e = assertThrows(UnreadableDocumentException.class,
                () -> new PdfExtractor().extract(pdf));

        assertEquals("no readable text", e.getMessage());
    }

    @Test
    void pdfWithOnlyNonBreakingSpacesThrowsNoReadableText() throws Exception {
        final byte[] pdf = toBytes(documentWithPages("\u00A0\u00A0 \u00A0"));

        final UnreadableDocumentException e = assertThrows(UnreadableDocumentException.class,
                () -> new PdfExtractor().extract(pdf));

        assertEquals("no readable text", e.getMessage());
    }

    @Test
    void passwordProtectedPdfThrowsPasswordProtected() throws Exception {
        final PDDocument document = documentWithPages("secret");
        final StandardProtectionPolicy policy = new StandardProtectionPolicy("owner", "user",
                new AccessPermission());
        policy.setEncryptionKeyLength(128);
        document.protect(policy);
        final byte[] pdf = toBytes(document);

        final UnreadableDocumentException e = assertThrows(UnreadableDocumentException.class,
                () -> new PdfExtractor().extract(pdf));

        assertEquals("password protected", e.getMessage());
    }

    @Test
    void garbageBytesThrowCorruptedFile() {
        final UnreadableDocumentException e = assertThrows(UnreadableDocumentException.class,
                () -> new PdfExtractor().extract("not a pdf".getBytes()));

        assertEquals("corrupted file", e.getMessage());
    }
}
