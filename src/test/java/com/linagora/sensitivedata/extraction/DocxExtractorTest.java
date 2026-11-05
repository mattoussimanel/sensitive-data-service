package com.linagora.sensitivedata.extraction;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.io.ByteArrayOutputStream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.apache.poi.xwpf.usermodel.XWPFTable;
import org.junit.jupiter.api.Test;

import com.linagora.sensitivedata.config.LimitsProperties;
import com.linagora.sensitivedata.domain.DocumentText;

class DocxExtractorTest {

    private static final LimitsProperties ONE_MB_LIMIT = new LimitsProperties(50, 1_000_000, 60, 1);

    @Test
    void extractsParagraphsAndTableCells() throws Exception {
        final XWPFDocument document = new XWPFDocument();
        document.createParagraph().createRun().setText("Intro");
        final XWPFTable table = document.createTable(1, 2);
        table.getRow(0).getCell(0).setText("A1");
        table.getRow(0).getCell(1).setText("B1");
        document.createParagraph().createRun().setText("Outro");
        final ByteArrayOutputStream out = new ByteArrayOutputStream();
        document.write(out);
        document.close();

        final DocumentText text = new DocxExtractor(ONE_MB_LIMIT).extract(out.toByteArray());

        assertEquals(1, text.pages().size());
        assertEquals("Intro\nA1\nB1\nOutro", text.pages().get(0).text());
    }

    @Test
    void zipBombIsRejected() throws Exception {
        // 5 MB of zeros compresses to a few KB: small on disk, over the 1 MB limit once unzipped.
        final ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream(out)) {
            zip.putNextEntry(new ZipEntry("word/document.xml"));
            zip.write(new byte[5 * 1024 * 1024]);
            zip.closeEntry();
        }

        final UnreadableDocumentException e = assertThrows(UnreadableDocumentException.class,
                () -> new DocxExtractor(ONE_MB_LIMIT).extract(out.toByteArray()));

        assertEquals("decompressed size exceeds limit", e.getMessage());
    }

    @Test
    void garbageBytesThrowCorruptedFile() {
        final UnreadableDocumentException e = assertThrows(UnreadableDocumentException.class,
                () -> new DocxExtractor(ONE_MB_LIMIT).extract("not a docx".getBytes()));

        assertEquals("corrupted file", e.getMessage());
    }
}
