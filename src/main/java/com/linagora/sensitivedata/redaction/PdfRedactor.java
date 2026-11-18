package com.linagora.sensitivedata.redaction;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.apache.pdfbox.pdmodel.graphics.image.LosslessFactory;
import org.apache.pdfbox.pdmodel.graphics.image.PDImageXObject;
import org.apache.pdfbox.rendering.ImageType;
import org.apache.pdfbox.rendering.PDFRenderer;

import com.linagora.sensitivedata.domain.AreaMatch;
import com.linagora.sensitivedata.domain.Match;
import com.linagora.sensitivedata.extraction.PdfLayout;

/**
 * Removes the text found by the detectors from a PDF. A page with at least one match is drawn to
 * an image with the matched areas painted over, and replaced by that image: the original text of
 * the page no longer exists in the file (only an unrelated page keeps its text layer). Pages
 * without a match are copied unchanged. The metadata of the original document is not copied.
 *
 * <p>A document that cannot be redacted safely is refused rather than half-redacted.
 */
public final class PdfRedactor {

    private static final float DPI = 150f;
    private static final float POINTS_PER_INCH = 72f;
    private static final float PADDING = 1.5f;

    private PdfRedactor() {
    }

    /** A painted area, in points from the top-left corner of the page. */
    private record Area(float x, float y, float width, float height, String label) {
    }

    public static byte[] redact(final byte[] pdf, final List<Match> matches, final RedactionStyle style) {
        return redact(pdf, matches, List.of(), style);
    }

    /** Also paints over the page areas (a signature): they have no text, only a rectangle. */
    public static byte[] redact(final byte[] pdf, final List<Match> matches, final List<AreaMatch> areas,
            final RedactionStyle style) {
        try (PDDocument source = Loader.loadPDF(pdf); PDDocument target = new PDDocument()) {
            final List<PdfLayout.Page> layout = PdfLayout.read(pdf);
            final Map<Integer, List<Match>> byPage = group(matches, layout);
            final Map<Integer, List<AreaMatch>> areasByPage = groupAreas(areas, layout.size());
            final PDFRenderer renderer = new PDFRenderer(source);
            for (int number = 1; number <= source.getNumberOfPages(); number++) {
                final PDPage original = source.getPage(number - 1);
                final List<Match> pageMatches = byPage.getOrDefault(number, List.of());
                final List<AreaMatch> pageAreas = areasByPage.getOrDefault(number, List.of());
                if (pageMatches.isEmpty() && pageAreas.isEmpty()) {
                    target.importPage(original);
                } else {
                    if (original.getRotation() % 360 != 0) {
                        throw new RedactionRefusedException("rotated page");
                    }
                    addRedactedPage(target, renderer, original, number, layout.get(number - 1), pageMatches,
                            pageAreas, style);
                }
            }
            final ByteArrayOutputStream out = new ByteArrayOutputStream();
            target.save(out);
            return out.toByteArray();
        } catch (IOException e) {
            throw new RedactionRefusedException("unreadable document");
        }
    }

    private static Map<Integer, List<Match>> group(final List<Match> matches, final List<PdfLayout.Page> layout) {
        final Map<Integer, List<Match>> byPage = new TreeMap<>();
        for (final Match match : matches) {
            if (match.page() > layout.size()
                    || match.end() > layout.get(match.page() - 1).text().length()) {
                throw new RedactionRefusedException("invalid position");
            }
            byPage.computeIfAbsent(match.page(), key -> new ArrayList<>()).add(match);
        }
        return byPage;
    }

    private static Map<Integer, List<AreaMatch>> groupAreas(final List<AreaMatch> areas, final int pages) {
        final Map<Integer, List<AreaMatch>> byPage = new TreeMap<>();
        for (final AreaMatch area : areas) {
            if (area.page() > pages) {
                throw new RedactionRefusedException("invalid position");
            }
            byPage.computeIfAbsent(area.page(), key -> new ArrayList<>()).add(area);
        }
        return byPage;
    }

    private static void addRedactedPage(final PDDocument target, final PDFRenderer renderer, final PDPage original,
            final int number, final PdfLayout.Page page, final List<Match> matches, final List<AreaMatch> pageAreas,
            final RedactionStyle style) throws IOException {
        final BufferedImage image = renderer.renderImageWithDPI(number - 1, DPI, ImageType.RGB);
        final float scale = DPI / POINTS_PER_INCH;
        final List<Area> areas = new ArrayList<>();
        for (final Match match : matches) {
            areas.addAll(areasOf(page, match));
        }
        for (final AreaMatch area : pageAreas) {
            areas.add(new Area(area.x() - PADDING, area.y() - PADDING, area.width() + 2 * PADDING,
                    area.height() + 2 * PADDING, "[" + area.type().name() + "]"));
        }
        final Graphics2D graphics = image.createGraphics();
        graphics.setColor(style == RedactionStyle.black ? Color.BLACK : new Color(200, 200, 200));
        for (final Area area : areas) {
            graphics.fillRect(Math.round(area.x() * scale), Math.round(area.y() * scale),
                    Math.round(area.width() * scale), Math.round(area.height() * scale));
        }
        graphics.dispose();

        final PDRectangle size = original.getCropBox();
        final PDPage redacted = new PDPage(new PDRectangle(size.getWidth(), size.getHeight()));
        target.addPage(redacted);
        final PDImageXObject picture = LosslessFactory.createFromImage(target, image);
        try (PDPageContentStream content = new PDPageContentStream(target, redacted)) {
            content.drawImage(picture, 0, 0, size.getWidth(), size.getHeight());
            if (style == RedactionStyle.label) {
                final PDType1Font font = new PDType1Font(Standard14Fonts.FontName.HELVETICA);
                for (final Area area : areas) {
                    if (area.label() != null) {
                        final float fontSize = Math.max(5f, Math.min(10f, area.height() - 2 * PADDING));
                        content.beginText();
                        content.setNonStrokingColor(Color.BLACK);
                        content.setFont(font, fontSize);
                        content.newLineAtOffset(area.x() + 1, size.getHeight() - area.y() - area.height() + PADDING + 1);
                        content.showText(area.label());
                        content.endText();
                    }
                }
            }
        }
    }

    /** One area per line of the match, so a value wrapped over two lines is covered on both. */
    private static List<Area> areasOf(final PdfLayout.Page page, final Match match) {
        final List<Area> areas = new ArrayList<>();
        float[] line = null;
        boolean first = true;
        for (int i = match.start(); i < match.end(); i++) {
            final float[] box = page.boxes().get(i);
            if (box == null) {
                continue;
            }
            if (line != null && sameLine(line, box)) {
                final float right = Math.max(line[0] + line[2], box[0] + box[2]);
                final float bottom = Math.max(line[1] + line[3], box[1] + box[3]);
                line[0] = Math.min(line[0], box[0]);
                line[1] = Math.min(line[1], box[1]);
                line[2] = right - line[0];
                line[3] = bottom - line[1];
            } else {
                if (line != null) {
                    areas.add(area(line, first ? match : null));
                    first = false;
                }
                line = box.clone();
            }
        }
        if (line != null) {
            areas.add(area(line, first ? match : null));
        }
        return areas;
    }

    private static boolean sameLine(final float[] line, final float[] box) {
        return Math.abs(box[1] - line[1]) < line[3] / 2;
    }

    /** Padded area; only the first area of a match carries the type label. */
    private static Area area(final float[] line, final Match labelled) {
        // Extra room above (tall capitals and accents poke out of the glyph box: seen on a real
        // render) and below (descenders go under the baseline).
        return new Area(line[0] - PADDING, line[1] - 0.12f * line[3] - PADDING, line[2] + 2 * PADDING,
                line[3] * 1.37f + 2 * PADDING, labelled == null ? null : "[" + labelled.type().name() + "]");
    }
}
