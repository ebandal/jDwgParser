package io.dwg.render;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.Shape;
import java.awt.geom.Path2D;
import java.awt.geom.Rectangle2D;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;

import io.dwg.render.MTextLayout.Piece;
import io.dwg.render.model.entity.Entity;

/** The formatting codes of MTEXT, with a font whose letters are boxes 0.6 wide in a cell of 1 (ink from 0.2 on). */
class MTextLayoutTest {

    private static final double E = 1e-6;

    private static final class Boxes extends TextFont {
        final boolean stroked;

        Boxes(boolean stroked) {
            this.stroked = stroked;
        }

        @Override
        double width(String s) {
            return s.length();                      // '(' is a box 1.3 high
        }

        @Override
        Shape outline(String s) {
            Path2D.Double p = new Path2D.Double();
            for (int i = 0; i < s.length(); i++) {
                if (s.charAt(i) != ' ') {
                    p.append(new Rectangle2D.Double(i + 0.2, 0, 0.6, s.charAt(i) == '(' ? 1.3 : 1), false);
                }
            }
            return p;
        }

        @Override
        double below() {
            return 0;
        }

        @Override
        boolean isStroked() {
            return stroked;
        }
    }

    private static final TextFont FILLED = new Boxes(false);

    private static List<Piece> pieces(String s, int attachment, double width, int style, double factor) {
        return MTextLayout.layout(FILLED, (name, big, shape, bold, italic) -> new Boxes(true), s, 10, 1, 0, attachment, width,
                style, factor);
    }

    /** The boxes of the letters as {left, bottom, width, height}, in the order of drawing. */
    private static List<double[]> letters(String s, double width) {
        return boxes(pieces(s, 1, width, 1, 1).get(0));
    }

    private static List<double[]> boxes(Piece p) {
        List<double[]> out = new ArrayList<>();
        double[] c = new double[6];
        Rectangle2D r = null;
        for (java.awt.geom.PathIterator it = p.path.getPathIterator(null); !it.isDone(); it.next()) {
            int k = it.currentSegment(c);
            if (k == java.awt.geom.PathIterator.SEG_MOVETO) {
                r = new Rectangle2D.Double(c[0], c[1], 0, 0);
            } else if (k == java.awt.geom.PathIterator.SEG_CLOSE) {
                out.add(new double[] {r.getX(), r.getY(), r.getWidth(), r.getHeight()});
            } else {
                r.add(c[0], c[1]);
            }
        }
        return out;
    }

    private static void at(double[] box, double... expected) {
        for (int i = 0; i < expected.length; i++) {
            assertEquals(expected[i], box[i], E, "value " + i + " of " + java.util.Arrays.toString(box));
        }
    }

    @Test
    void heightsOfRunsAndGroups() {
        List<double[]> b = letters("A{\\H0.5x;A}\\H20;A", 0);
        at(b.get(0), 0, -20, 6, 10);
        at(b.get(1), 9, -20, 3, 5);             // 8 + 5 * 0.2
        at(b.get(2), 17, -20, 12, 20);
    }

    @Test
    void distanceOfLines() {
        at(letters("A\\PA", 0).get(1), 0, -10 - 50 / 3.0);
        // a third of the line above and a third of the height of the entity between
        at(letters("A\\P\\H5;A", 0).get(1), 0, -10 - 20 / 3.0 - 5);
        at(letters("\\H5;A\\P\\H10;A", 0).get(1), 0, -5 - 5 - 10);
        at(letters("A\\P\\PA", 0).get(1), 0, -10 - 100 / 3.0);
        at(letters("\\pxsm1.5;A\\PA", 0).get(1), 0, -10 - 25);
        at(boxes(pieces("A\\P\\H20;A", 1, 0, 1, 1.5).get(0)).get(1), 0, -10 - 15 - 20);
        at(boxes(pieces("A\\P\\H20;A", 1, 0, 2, 1.5).get(0)).get(1), 0, -10 - 25);
    }

    @Test
    void extentReachesBelowTheLastLineWithExactSpacing() {
        double[] extent = new double[2];
        MTextLayout.layout(TextFont.SYSTEM, (name, big, shape, bold, italic) -> null, "H", 3.0, 1.0, 0.0, 1, 0.0,
                MTextLayout.EXACTLY, 1.0, false, extent);
        assertEquals(0.0, extent[0], 1e-9);
        assertEquals(-4.0, extent[1], 1e-6);
        List<Piece> line = MTextLayout.layout(TextFont.SYSTEM, (name, big, shape, bold, italic) -> null, "H", 3.0, 1.0,
                0.0, 7, 0.0, 1, 1.0, false, extent);
        // the letter stands on the bottom; in some system fonts it reaches below the baseline
        double depth = Math.max(0.0, -3.0 * TextFont.SYSTEM.outline("H").getBounds2D().getMinY());
        assertEquals(3.0 + depth, extent[0], 1e-6);
        assertEquals(0.0, line.get(0).path.getBounds2D().getMinY(), 1e-6);
        assertEquals(0.0, extent[1], 1e-9);
    }

    @Test
    void firstLineIsAtTheTextHeightWithExactSpacing() {
        at(boxes(pieces("\\H20;A", 1, 0, 2, 1).get(0)).get(0), 0, -10);
        at(boxes(pieces("\\H5;A\\PA", 1, 0, 2, 1).get(0)).get(0), 0, -10);
        at(boxes(pieces("\\H20;A", 1, 0, 1, 1).get(0)).get(0), 0, -20);
    }

    @Test
    void lettersAboveTheTextHeightMoveTheirLine() {
        List<double[]> b = letters("A(\\PA(\\PA", 0);
        at(b.get(0), 0, -13);
        at(b.get(2), 0, -13 - 50 / 3.0 - 3);
        at(b.get(4), 0, -13 - 100 / 3.0 - 3);
    }

    @Test
    void attachmentAtTheBottom() {
        at(boxes(pieces("A", 7, 0, 1, 1).get(0)).get(0), 0, 0);
        at(boxes(pieces("A", 7, 0, 2, 1).get(0)).get(0), 0, 10 / 3.0);
        at(boxes(pieces("\\LA", 7, 0, 1, 1).get(0)).get(0), 0, 2);
        at(boxes(pieces("A", 5, 0, 1, 1).get(0)).get(0), -3, -5);
    }

    @Test
    void linesUnderOverAndThrough() {
        List<Piece> p = pieces("\\LA A\\l A", 1, 0, 1, 1);
        assertEquals(2, p.size());
        assertTrue(p.get(1).stroked, "the line is a stroke, whatever the font");
        Rectangle2D r = p.get(1).path.getBounds2D();
        assertEquals(-2, r.getMinX(), E);
        assertEquals(28, r.getMaxX(), E);
        assertEquals(-13, r.getMinY(), E, "lower than with a shape font");
        assertEquals(0.5, pieces("\\OA", 1, 0, 1, 1).get(1).path.getBounds2D().getMaxY(), E);
        assertEquals(-5, pieces("\\KA", 1, 0, 1, 1).get(1).path.getBounds2D().getMinY(), E);
    }

    private static List<double[]> sideways(String s, int attachment, double width, int style, double factor, double[] extent) {
        return boxes(MTextLayout.layout(FILLED, (name, big, shape, bold, italic) -> null, s, 10, 1, 0, attachment, width,
                style, factor, true, extent).get(0));
    }

    @Test
    void linesBesideEachOther() {
        double gap = 20 / 3.0;
        List<double[]> b = sideways("AA\\PA\\P\\PA", 1, 0, 1, 1, null);
        at(b.get(0), 0, 0);                         // the insertion point is on the baseline
        at(b.get(2), 20 + gap, 0);
        at(b.get(3), 20 + gap + 10 + gap + 10 + gap, 0);
        at(sideways("AA\\PA", 1, 0, 1, 2, null).get(2), 2 * (20 + gap), 0);
        at(sideways("AA\\PA", 1, 0, 2, 1.5, null).get(2), 30, 0);
        at(sideways("AA\\PA", 9, 0, 1, 1, null).get(0), -(30 + gap), 10);
        at(sideways("A{\\C1;A}\\PA", 1, 0, 1, 1, null).get(1), 10 + gap, 0);
        double[] extent = new double[4];
        sideways("AA\\PA", 1, 35, 1, 1, extent);
        assertArrayEquals(new double[] {0, -35, 0, 30 + gap}, extent, E);
    }

    @Test
    void linesBesideEachOtherAreWrappedByTheHeightsOfTheirWords() {
        // the heights of two words and the width of the space between are 30
        List<double[]> b = sideways("AA AA AA", 1, 30, 1, 1, null);
        at(b.get(2), 30, 0);
        at(b.get(4), 60 + 20 / 3.0, 0);
        at(sideways("AA AA AA", 1, 29, 1, 1, null).get(2), 30 + 20 / 3.0, 0);
    }

    @Test
    void stackedTexts() {
        List<Piece> p = pieces("A\\S1/22;A", 1, 0, 1, 1);
        List<double[]> b = boxes(p.get(0));
        double base = -70 / 3.0;
        at(b.get(0), 0, base);
        at(b.get(1), 8 + 5, base + 40 / 3.0);   // in the middle of the wider one, from its ink on
        at(b.get(2), 8, base);
        at(b.get(3), 18, base);
        at(b.get(4), 8 + 18 + 2, base);         // the lower text ends with its cell
        assertEquals(base + 70 / 6.0, p.get(1).path.getBounds2D().getMinY(), E);

        b = letters("\\S1^22;", 0);
        at(b.get(0), 0, -10);                   // no line: from the left
        b = letters("\\S1#2;", 0);
        at(b.get(0), 0, -10);
        at(b.get(1), 6 + 10 / 3.0, -20);
        b = letters("A\\S2^ ;", 0);
        at(b.get(1), 8, -10);                   // over nothing: a third higher than the letter
        b = letters("\\A1;A\\S1/2;", 0);
        at(b.get(0), 0, -5 - 70 / 6.0);         // the letter beside the middle of the stack
        at(b.get(2), 8, base);
    }

    @Test
    void widthSlantTrackingAndColor() {
        at(letters("\\W2;A", 0).get(0), 0, -10, 12, 10);
        at(letters("\\T2;AA", 0).get(1), 20, -10);
        List<Piece> p = pieces("A\\C1;A{\\c255;A}A\\C256;A", 1, 0, 1, 1);
        assertEquals(4, p.size());
        assertEquals(MTextLayout.OWN_COLOR, p.get(0).color);
        assertEquals(1, p.get(1).color);
        assertEquals(2, boxes(p.get(1)).size());
        assertEquals(Entity.TRUE_COLOR | 0xFF0000, p.get(2).color);
        assertEquals(Entity.COLOR_BYLAYER, p.get(3).color);
    }

    @Test
    void fontsOfRuns() {
        List<Piece> p = pieces("A{\\Ftxt.shx;A}A", 1, 0, 1, 1);
        assertEquals(2, p.size());
        assertFalse(p.get(0).stroked);
        assertTrue(p.get(1).stroked);
        List<String> asked = new ArrayList<>();
        MTextLayout.layout(FILLED, (n, b, shape, bold, italic) -> {
            asked.add(n + ' ' + b + ' ' + shape + ' ' + bold + ' ' + italic);
            return null;
        }, "\\fArial|b1|i0|c0;A\\fTxt|b0|i1;A\\Ftxt.shx,big.shx;A\\fa.shx;A", 10, 1, 0, 1, 0, 1, 1);
        assertEquals(java.util.Arrays.asList("Arial  false true false", "Txt  false false true", "txt.shx big.shx true false false",
                "a.shx  true false false"), asked);
    }

    @Test
    void paragraphs() {
        List<double[]> b = letters("\\pi20;AA AA", 45);
        at(b.get(0), 20, -10);
        at(b.get(2), 0, -10 - 50 / 3.0);
        b = letters("\\pi-5,l5,r10;AA AA", 45);
        at(b.get(0), 0, -10);
        at(b.get(2), 5, -10 - 50 / 3.0);
        at(letters("\\pqc;A", 46).get(0), 20, -10);
        at(letters("\\pqr;A\\pq*;\\PA", 46).get(0), 0, -10);
        at(letters("\\pqr;A", 46).get(0), 40, -10);
        b = letters("\\pqj;A A A", 30);
        at(b.get(1), 24, -10);                  // widened
        at(b.get(2), 0, -10 - 50 / 3.0);        // the last line is not
    }

    @Test
    void tabs() {
        at(letters("A\tA", 0).get(1), 40, -10);
        at(letters("\\pi-12,l12;A\tA", 90).get(1), 12, -10);
        List<double[]> b = letters("\\pt30,50;A\tA\tA\tA", 200);
        at(b.get(1), 30, -10);
        at(b.get(2), 50, -10);
        at(b.get(3), 80, -10);
        at(letters("\\pt30;A\tA", 0).get(1), 40, -10);
        at(letters("\\pt30;\\ptz;A\tA", 200).get(1), 40, -10);
    }

    @Test
    void spacesAtTheEndOfALineHaveNoLine() {
        double letter = lineEnd("\\LA\\PA");
        assertEquals(letter, lineEnd("\\LA   \\PA"), E);
        assertEquals(letter, lineEnd("\\LA {\\H5;  }\\PA"), E);
        assertEquals(letter + 10, lineEnd("\\LA\\~\\PA"), E);
        assertTrue(lineEnd("\\LA\t\\PA") > letter + 10);
    }

    /** The right end of the lines drawn under a text. */
    private static double lineEnd(String s) {
        for (Piece p : pieces(s, 1, 0, 1, 1)) {
            if (p.stroked) {
                return p.path.getBounds2D().getMaxX();
            }
        }
        throw new AssertionError("no line");
    }

    @Test
    void nonBreakingSpaceAndEscapes() {
        assertEquals(-10, letters("A\\~A", 12).get(1)[1], E);
        assertEquals(1, letters("\\{", 0).size());
        assertEquals(1, letters("%%c", 0).size());
        assertEquals(1, letters("\\U+00B0", 0).size());
    }

    @Test
    void damagedCodesDoNotThrow() {
        java.util.Random r = new java.util.Random(7);
        String[] parts = {"\\", "{", "}", "\\H", "x;", ";", "\\S", "^", "/", "#", "\\p", "i", ",", "t", "z", "1", "-5", "A", " ", "\t", "\\P",
                "\\L", "\\A", "\\f", "|b1", "\\C", "\\c", "\\U+", "%%", "\n", "1e999", "q", "j", "\\W", "\\T", "\\Q", "90", "\\pqj;"};
        for (int i = 0; i < 20000; i++) {
            StringBuilder s = new StringBuilder();
            for (int n = r.nextInt(14); n >= 0; n--) {
                s.append(parts[r.nextInt(parts.length)]);
            }
            for (Piece p : pieces(s.toString(), r.nextInt(11), r.nextInt(3) * 20, r.nextInt(3), r.nextInt(3))) {
                Rectangle2D b = p.path.getBounds2D();
                assertFalse(Double.isNaN(b.getX() + b.getY() + b.getWidth() + b.getHeight()), s.toString());
            }
        }
        assertTrue(pieces(null, 1, 0, 1, 1).isEmpty());
    }
}
