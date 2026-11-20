package com.linagora.sensitivedata.extraction;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

import org.apache.poi.xwpf.usermodel.IBodyElement;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.apache.poi.xwpf.usermodel.XWPFParagraph;
import org.apache.poi.xwpf.usermodel.XWPFTable;
import org.apache.poi.xwpf.usermodel.XWPFTableCell;
import org.apache.poi.xwpf.usermodel.XWPFTableRow;
import org.springframework.stereotype.Component;

import com.linagora.sensitivedata.config.LimitsProperties;
import com.linagora.sensitivedata.domain.DocumentText;
import com.linagora.sensitivedata.domain.PageText;
import com.linagora.sensitivedata.domain.ReasonCode;

@Component
public class DocxExtractor implements TextExtractor {

    private final long maxDecompressedBytes;

    public DocxExtractor(final LimitsProperties limits) {
        this.maxDecompressedBytes = limits.maxDecompressedMb() * 1024L * 1024L;
    }

    @Override
    public boolean supports(final String filename) {
        return filename != null && filename.toLowerCase(Locale.ROOT).endsWith(".docx");
    }

    @Override
    public DocumentText extract(final byte[] content) throws UnreadableDocumentException {
        checkDecompressedSize(content);
        final List<String> lines = new ArrayList<>();
        try (XWPFDocument document = new XWPFDocument(new ByteArrayInputStream(content))) {
            for (final IBodyElement element : document.getBodyElements()) {
                if (element instanceof XWPFParagraph paragraph) {
                    lines.add(paragraph.getText());
                } else if (element instanceof XWPFTable table) {
                    for (final XWPFTableRow row : table.getRows()) {
                        for (final XWPFTableCell cell : row.getTableCells()) {
                            lines.add(cell.getText());
                        }
                    }
                }
            }
        } catch (IOException | RuntimeException e) {
            throw new UnreadableDocumentException(ReasonCode.CORRUPTED_FILE);
        }
        return new DocumentText(List.of(new PageText(1, String.join("\n", lines))));
    }

    /**
     * Counts the bytes while unzipping and aborts as soon as the limit is passed, so a zip bomb
     * is never fully expanded in memory.
     */
    private void checkDecompressedSize(final byte[] content) throws UnreadableDocumentException {
        final byte[] buffer = new byte[8192];
        long total = 0;
        try (ZipInputStream zip = new ZipInputStream(new ByteArrayInputStream(content))) {
            ZipEntry entry = zip.getNextEntry();
            while (entry != null) {
                int read = zip.read(buffer);
                while (read != -1) {
                    total += read;
                    if (total > maxDecompressedBytes) {
                        throw new UnreadableDocumentException(ReasonCode.DECOMPRESSED_SIZE_EXCEEDED);
                    }
                    read = zip.read(buffer);
                }
                entry = zip.getNextEntry();
            }
        } catch (IOException | RuntimeException e) {
            throw new UnreadableDocumentException(ReasonCode.CORRUPTED_FILE);
        }
    }
}
