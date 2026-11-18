package com.linagora.sensitivedata.extraction;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.apache.pdfbox.contentstream.PDFStreamEngine;
import org.apache.pdfbox.contentstream.operator.DrawObject;
import org.apache.pdfbox.contentstream.operator.Operator;
import org.apache.pdfbox.contentstream.operator.state.Concatenate;
import org.apache.pdfbox.contentstream.operator.state.Restore;
import org.apache.pdfbox.contentstream.operator.state.Save;
import org.apache.pdfbox.contentstream.operator.state.SetGraphicsStateParameters;
import org.apache.pdfbox.contentstream.operator.state.SetMatrix;
import org.apache.pdfbox.cos.COSBase;
import org.apache.pdfbox.cos.COSName;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.graphics.PDXObject;
import org.apache.pdfbox.pdmodel.graphics.form.PDFormXObject;
import org.apache.pdfbox.pdmodel.graphics.image.PDImageXObject;
import org.apache.pdfbox.util.Matrix;

import com.linagora.sensitivedata.domain.AreaMatch;
import com.linagora.sensitivedata.domain.EntityType;

/**
 * A handwritten signature scanned into a picture: a small picture placed right below, or right
 * after, a word of a signature block ("Signature", "Lu et approuvé", "Bon pour accord"...).
 *
 * <p>This is a heuristic, not a proof. A small logo placed under a title that contains the word
 * "signature" would be taken for a signature, and a signature block written with other words is
 * missed. The sizes and distances below were chosen on fictitious documents only.
 */
final class PdfSignatureImages {

    /** Words of a signature block, with or without accents, in any case. */
    private static final Pattern WORDS = Pattern.compile(
            "\\b(?:signatures?|signed|sign\u00e9(?:e|s|es)?|lu et approuv\u00e9|bon pour accord)\\b",
            Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE | Pattern.UNICODE_CHARACTER_CLASS);

    /** A picture bigger than this is a photo or a banner, smaller than the minimum a dot or a rule (points). */
    private static final float MAX_WIDTH = 300;
    private static final float MAX_HEIGHT = 150;
    private static final float MIN_WIDTH = 20;
    private static final float MIN_HEIGHT = 10;

    /** How far below the word, or to its right, the picture may start (points). */
    private static final float BELOW_REACH = 80;
    private static final float RIGHT_REACH = 150;
    /** The picture may start this much before the end of the word, and the lines of the word are widened by this much. */
    private static final float TOLERANCE = 5;
    private static final float BAND = 40;
    /** A picture inside an area already found is the same signature when it covers at least this share. */
    private static final float SAME_AREA = 0.5f;

    private PdfSignatureImages() {
    }

    /**
     * The pictures taken for a signature, except those inside an area already found ({@code known}:
     * a signed field and its picture are one signature). A document that cannot be read gives none.
     */
    static List<AreaMatch> read(final PDDocument document, final List<AreaMatch> known) {
        final List<AreaMatch> found = new ArrayList<>();
        try {
            List<PdfLayout.Page> layout = null;
            for (int index = 0; index < document.getNumberOfPages(); index++) {
                final List<float[]> pictures = pictures(document.getPage(index));
                if (pictures.isEmpty()) {
                    continue;
                }
                if (layout == null) {
                    layout = PdfLayout.read(document);
                }
                final List<float[]> words = words(layout.get(index));
                for (final float[] picture : pictures) {
                    final AreaMatch area = new AreaMatch(EntityType.SIGNATURE, index + 1, picture[0], picture[1],
                            picture[2], picture[3]);
                    if (words.stream().anyMatch(word -> near(word, picture)) && !covered(area, known)) {
                        found.add(area);
                    }
                }
            }
        } catch (IOException | RuntimeException e) {
            return List.of();
        }
        return found;
    }

    /** The pictures of a page that have the size of a signature, as [x, y, width, height] from the top-left corner. */
    private static List<float[]> pictures(final PDPage page) throws IOException {
        final Locator locator = new Locator();
        locator.processPage(page);
        final PDRectangle crop = page.getCropBox();
        final List<float[]> pictures = new ArrayList<>();
        for (final float[] box : locator.boxes) {
            final float width = box[2];
            final float height = box[3];
            if (width >= MIN_WIDTH && width <= MAX_WIDTH && height >= MIN_HEIGHT && height <= MAX_HEIGHT) {
                // PDF coordinates start at the bottom-left corner; the service uses the top-left corner.
                pictures.add(new float[] { box[0] - crop.getLowerLeftX(), crop.getUpperRightY() - (box[1] + height),
                        width, height });
            }
        }
        return pictures;
    }

    /** The signature words of a page, as [left, top, right, bottom] from the top-left corner. */
    private static List<float[]> words(final PdfLayout.Page page) {
        final List<float[]> words = new ArrayList<>();
        final Matcher matcher = WORDS.matcher(page.text());
        while (matcher.find()) {
            float left = Float.MAX_VALUE;
            float top = Float.MAX_VALUE;
            float right = -Float.MAX_VALUE;
            float bottom = -Float.MAX_VALUE;
            for (int i = matcher.start(); i < matcher.end() && i < page.boxes().size(); i++) {
                final float[] box = page.boxes().get(i);
                if (box != null) {
                    left = Math.min(left, box[0]);
                    top = Math.min(top, box[1]);
                    right = Math.max(right, box[0] + box[2]);
                    bottom = Math.max(bottom, box[1] + box[3]);
                }
            }
            if (left <= right) {
                words.add(new float[] { left, top, right, bottom });
            }
        }
        return words;
    }

    /** The picture starts just below the word, or just after it on the same line. */
    private static boolean near(final float[] word, final float[] picture) {
        final float left = picture[0];
        final float top = picture[1];
        final float right = left + picture[2];
        final float bottom = top + picture[3];
        final boolean below = top >= word[3] - TOLERANCE && top - word[3] <= BELOW_REACH
                && right > word[0] - BAND && left < word[2] + RIGHT_REACH;
        final boolean after = left >= word[2] - TOLERANCE && left - word[2] <= RIGHT_REACH
                && bottom > word[1] - BAND && top < word[3] + BAND;
        return below || after;
    }

    /** True when most of the area lies inside an area of the same page already found. */
    private static boolean covered(final AreaMatch area, final List<AreaMatch> known) {
        for (final AreaMatch other : known) {
            if (other.page() != area.page()) {
                continue;
            }
            final float overlapX = Math.min(area.x() + area.width(), other.x() + other.width())
                    - Math.max(area.x(), other.x());
            final float overlapY = Math.min(area.y() + area.height(), other.y() + other.height())
                    - Math.max(area.y(), other.y());
            if (overlapX > 0 && overlapY > 0 && overlapX * overlapY >= SAME_AREA * area.width() * area.height()) {
                return true;
            }
        }
        return false;
    }

    /** Notes where each picture is drawn on a page: [x, y, width, height] from the bottom-left corner. */
    private static final class Locator extends PDFStreamEngine {

        private final List<float[]> boxes = new ArrayList<>();

        Locator() {
            addOperator(new Concatenate(this));
            addOperator(new DrawObject(this));
            addOperator(new SetGraphicsStateParameters(this));
            addOperator(new Save(this));
            addOperator(new Restore(this));
            addOperator(new SetMatrix(this));
        }

        @Override
        protected void processOperator(final Operator operator, final List<COSBase> operands) throws IOException {
            if ("Do".equals(operator.getName()) && !operands.isEmpty() && operands.get(0) instanceof COSName name) {
                final PDXObject object = getResources().getXObject(name);
                if (object instanceof PDImageXObject) {
                    final Matrix matrix = getGraphicsState().getCurrentTransformationMatrix();
                    final float a = matrix.getValue(0, 0);
                    final float d = matrix.getValue(1, 1);
                    // A picture is drawn in a unit square: a negative scale means it is flipped.
                    boxes.add(new float[] { a < 0 ? matrix.getTranslateX() + a : matrix.getTranslateX(),
                            d < 0 ? matrix.getTranslateY() + d : matrix.getTranslateY(), Math.abs(a), Math.abs(d) });
                } else if (object instanceof PDFormXObject form) {
                    showForm(form);
                }
            } else {
                super.processOperator(operator, operands);
            }
        }
    }
}
