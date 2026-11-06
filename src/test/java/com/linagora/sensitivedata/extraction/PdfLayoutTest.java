package com.linagora.sensitivedata.extraction;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.InputStream;
import java.util.List;

import org.junit.jupiter.api.Test;

import com.linagora.sensitivedata.domain.PageText;

class PdfLayoutTest {

    private static byte[] payslip() throws IOException {
        try (InputStream in = PdfLayoutTest.class.getClassLoader().getResourceAsStream("testset/payslip.pdf")) {
            return in.readAllBytes();
        }
    }

    @Test
    void theTextOfEachPageIsExactlyWhatTheExtractorReads() throws Exception {
        final byte[] pdf = payslip();

        final List<PdfLayout.Page> layout = PdfLayout.read(pdf);
        final List<PageText> extracted = new PdfExtractor().extract(pdf).pages();

        assertEquals(extracted.size(), layout.size());
        for (int i = 0; i < layout.size(); i++) {
            assertEquals(extracted.get(i).text(), layout.get(i).text());
            assertEquals(extracted.get(i).number(), layout.get(i).number());
        }
    }

    @Test
    void thereIsOneBoxPerCharacterAndWordsHaveARealArea() throws Exception {
        final PdfLayout.Page page = PdfLayout.read(payslip()).get(0);

        assertEquals(page.text().length(), page.boxes().size());
        final int start = page.text().indexOf("Camille Moreau");
        for (int i = start; i < start + "Camille Moreau".length(); i++) {
            final float[] box = page.boxes().get(i);
            if (page.text().charAt(i) != ' ') {
                assertNotNull(box, "a letter has a box");
                assertTrue(box[2] > 0 && box[3] > 0, "positive width and height");
                assertTrue(box[0] >= 0 && box[1] >= 0 && box[0] < 612 && box[1] < 792, "inside the page");
            }
        }
    }

    @Test
    void lettersOfTheSameWordAreSideBySideOnTheSameLine() throws Exception {
        final PdfLayout.Page page = PdfLayout.read(payslip()).get(0);
        final int start = page.text().indexOf("Camille");

        final float[] first = page.boxes().get(start);
        final float[] second = page.boxes().get(start + 1);

        assertTrue(second[0] > first[0], "the next letter is further right");
        assertEquals(first[1], second[1], 0.5f);
    }
}
