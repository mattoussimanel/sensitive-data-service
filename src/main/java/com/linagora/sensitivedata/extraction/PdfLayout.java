package com.linagora.sensitivedata.extraction;

import java.io.IOException;
import java.io.StringWriter;
import java.util.ArrayList;
import java.util.List;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.apache.pdfbox.text.TextPosition;

/**
 * The text of each PDF page, exactly as {@link PdfExtractor} reads it, with the area of every
 * character. A match found in the text (page, start, end) can therefore be located on the page.
 */
public final class PdfLayout {

    /**
     * @param boxes one {@code [x, y, width, height]} per character of {@code text}, in points from
     *        the top-left corner of the page; {@code null} for characters with no glyph (line breaks)
     */
    public record Page(int number, String text, List<float[]> boxes) {
    }

    private PdfLayout() {
    }

    public static List<Page> read(final byte[] pdf) throws IOException {
        try (PDDocument document = Loader.loadPDF(pdf)) {
            return read(document);
        }
    }

    /** The same for a document that is already open (it stays open). */
    public static List<Page> read(final PDDocument document) throws IOException {
        final List<Page> pages = new ArrayList<>();
        for (int number = 1; number <= document.getNumberOfPages(); number++) {
            pages.add(readPage(document, number));
        }
        return pages;
    }

    private static Page readPage(final PDDocument document, final int number) throws IOException {
        final StringWriter output = new StringWriter();
        final Recorder stripper = new Recorder(output);
        // Same settings as PdfExtractor: the text must be identical.
        stripper.setSortByPosition(true);
        stripper.setStartPage(number);
        stripper.setEndPage(number);
        stripper.writeText(document, output);
        final String text = output.toString();
        final List<float[]> boxes = stripper.boxes;
        while (boxes.size() < text.length()) {
            boxes.add(null);
        }
        return new Page(number, text, boxes);
    }

    /** Notes the box of every character written by the stripper. */
    private static final class Recorder extends PDFTextStripper {

        private final StringWriter writer;
        private final List<float[]> boxes = new ArrayList<>();

        Recorder(final StringWriter writer) throws IOException {
            this.writer = writer;
        }

        @Override
        protected void writeString(final String text, final List<TextPosition> positions) throws IOException {
            final int start = writer.getBuffer().length();
            while (boxes.size() < start) {
                boxes.add(null); // separators written by the stripper itself
            }
            super.writeString(text, positions);
            for (int i = 0; i < text.length(); i++) {
                boxes.add(boxOf(positions, text, i));
            }
        }

        /** The glyph of character {@code index}: exact when counts match, proportional otherwise. */
        private static float[] boxOf(final List<TextPosition> positions, final String text, final int index) {
            if (positions.isEmpty()) {
                return null;
            }
            int unicodeLength = 0;
            for (final TextPosition position : positions) {
                unicodeLength += position.getUnicode().length();
            }
            TextPosition chosen = positions.get(Math.min(positions.size() - 1,
                    (int) ((long) index * positions.size() / Math.max(1, text.length()))));
            if (unicodeLength == text.length()) {
                int seen = 0;
                for (final TextPosition position : positions) {
                    seen += position.getUnicode().length();
                    if (index < seen) {
                        chosen = position;
                        break;
                    }
                }
            }
            final float height = chosen.getHeightDir();
            return new float[] { chosen.getXDirAdj(), chosen.getYDirAdj() - height, chosen.getWidthDirAdj(),
                    height };
        }
    }
}
