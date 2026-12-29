package io.dwg.render;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.geom.PathIterator;
import java.awt.geom.Rectangle2D;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import io.dwg.render.model.Drawing;
import io.dwg.render.model.TextStyle;
import io.dwg.render.model.entity.MText;
import io.dwg.render.model.entity.Text;

/** Shape fonts, with small fonts made here (no font file may be part of the repository). */
class ShxFontTest {

    private static final int[] HEAD = {10, 2, 0, 0};

    @Test
    void vectorsAndDisplacements() throws IOException {
        // pen up 4 to the right, down: 3 up, then (2, -1), then two pairs, then a move of the pen up
        ShxFont f = ShxFont.read(shapes("shapes 1.0", 65, 2, 0x40, 1, 0x34, 8, 2, -1, 9, 1, 1, 1, -1, 0, 0, 2, 0x10, 0));
        ShxFont.Glyph g = f.glyph(65);
        assertEquals("M4,0 L4,3 L6,2 L7,3 L8,2 ", text(g));
        assertEquals(9, g.advance, 1e-9);
        assertNull(f.glyph(66));
        assertTrue(f.isFont());
        assertEquals(10, f.height(), 0);
    }

    @Test
    void diagonalVectorsReachTheirLengthOnTheLongerSide() throws IOException {
        ShxFont f = ShxFont.read(shapes("shapes 1.1", 65, 0x21, 0x42, 0x23, 0));
        assertEquals("M0,0 L2,1 L6,5 L7,7 ", text(f.glyph(65)));
    }

    @Test
    void scaleStackAndVerticalOnlyCommands() throws IOException {
        // 14 skips the next command, with its arguments
        ShxFont f = ShxFont.read(shapes("shapes 1.0", 65, 14, 8, 50, 50, 5, 4, 3, 0x10, 3, 2, 0x20, 6, 0x14, 0));
        assertEquals("M0,0 L3,0 L6,0 M0,0 L0,1.5 ", text(f.glyph(65)));
    }

    @Test
    void arcs() throws IOException {
        // 10: radius 2 from octant 0, 2 octants; clockwise with bit 7. 12: a half circle
        assertEnd(2, 2, new int[] {2, 0x60, 1, 10, 2, 0x02, 0}, 6);
        assertEnd(4 + 2, -2, new int[] {2, 0x40, 1, 10, 2, 0xA2, 0}, 4);
        ShxFont.Glyph half = ShxFont.read(shapes("shapes 1.0", 65, 12, 0, 10, 127, 0)).glyph(65);
        Rectangle2D b = bounds(half);
        assertEquals(0, b.getMinX(), 0.05);
        assertEquals(5, b.getMaxX(), 0.05);
        assertEquals(0, half.advance, 1e-9);
        // the example of the published description of code 11: radius 3 from 55 to 95 degrees
        ShxFont.Glyph part = ShxFont.read(shapes("shapes 1.0", 65, 11, 56, 28, 0, 3, 0x12, 0)).glyph(65);
        assertEquals(3 * (Math.cos(Math.toRadians(95)) - Math.cos(Math.toRadians(55))), part.advance, 0.02);
    }

    private static void assertEnd(double x, double y, int[] codes, double from) throws IOException {
        ShxFont.Glyph g = ShxFont.read(shapes("shapes 1.0", 65, codes)).glyph(65);
        double[] p = new double[6];
        double[] last = new double[2];
        for (PathIterator it = g.path.getPathIterator(null); !it.isDone(); it.next()) {
            int n = it.currentSegment(p) == PathIterator.SEG_CUBICTO ? 4 : 0;
            last = new double[] {p[n], p[n + 1]};
        }
        assertEquals(from == 6 ? 4 : x, last[0], 1e-9);
        assertEquals(y, last[1], 1e-9);
    }

    @Test
    void subshapesOfTheThreeKinds() throws IOException {
        Map<Integer, int[]> m = new LinkedHashMap<>();
        m.put(0, new int[] {10, 2, 0, 0, 0, 0});
        m.put(0x0141, new int[] {0x34, 0});
        m.put(65, new int[] {7, 1, 0x41, 0x20, 0});                         // two bytes in a Unicode font
        assertEquals("M0,0 L0,3 L2,3 ", text(ShxFont.read(unifont(m)).glyph(65)));

        m = new LinkedHashMap<>();
        m.put(0, new int[] {10, 0, 2, 5, 0});                               // extended: cells of 5 x 10
        m.put(0xB0A1, new int[] {1, 9, 5, 0, 0, 10, 0, 0, 0});
        m.put(0xB0A2, new int[] {7, 0, 0xB0, 0xA1, 1, 2, 10, 5, 2, 0x70, 0});
        ShxFont big = ShxFont.read(bigfont(m));
        ShxFont.Glyph g = big.glyph(0xB0A2);
        assertEquals("M1,2 L11,2 L11,7 ", text(g));
        assertEquals(7, g.advance, 1e-9, "a primitive does not move the pen");
        assertTrue(big.isBig());
    }

    @Test
    void aShapeThatCallsItselfEnds() throws IOException {
        ShxFont f = ShxFont.read(shapes("shapes 1.0", 65, 0x10, 7, 65, 7, 65, 0));
        assertNotNull(f.glyph(65));
    }

    @Test
    void damagedFontsAreRefusedOrRead() {
        assertThrows(IOException.class, () -> ShxFont.read("not a font".getBytes(StandardCharsets.US_ASCII)));
        Random random = new Random(7);
        byte[] good = shapes("shapes 1.0", 65, 0x34, 10, 2, 0x12, 7, 65, 9, 1, 1, 0, 0, 0);
        for (int i = 0; i < 5000; i++) {
            byte[] bad = Arrays.copyOf(good, i % 3 == 0 ? random.nextInt(good.length) : good.length);
            for (int k = 0; k < 3 && bad.length > 25; k++) {
                bad[25 + random.nextInt(bad.length - 25)] = (byte) random.nextInt(256);
            }
            try {
                ShxFont f = ShxFont.read(bad);
                for (int c = 0; c < 256; c++) f.glyph(c);
            } catch (IOException e) {
                // refused
            }
        }
    }

    // --- choosing and drawing ---

    @Test
    void fontsAreFoundByNameInTheFolders(@TempDir Path dir) throws IOException {
        Files.write(dir.resolve("Mine.SHX"), shapes("shapes 1.0", 65, 0x34, 0));
        FontFolders f = new FontFolders(Collections.singletonList(dir));
        assertTrue(f.font("mine", "", StandardCharsets.US_ASCII).isStroked());
        assertTrue(f.font("C:\\fonts\\MINE.shx", null, StandardCharsets.US_ASCII).isStroked());
        assertSame(TextFont.SYSTEM, f.font("mine.ttf", "", StandardCharsets.US_ASCII));
        assertSame(TextFont.SYSTEM, f.font("other.shx", "", StandardCharsets.US_ASCII));
        assertSame(TextFont.SYSTEM, f.font("", "", StandardCharsets.US_ASCII));
        Files.write(dir.resolve("simplex.shx"), shapes("shapes 1.0", 65, 0x34, 0));
        f = new FontFolders(Collections.singletonList(dir));
        assertTrue(f.font("other.shx", "", StandardCharsets.US_ASCII).isStroked(), "simplex stands for it");
        io.dwg.render.model.TextStyle style = new io.dwg.render.model.TextStyle();
        assertTrue(f.font(style, StandardCharsets.US_ASCII).isStroked(), "and for no font at all");
        style.fontFile = "missing.ttf";
        assertTrue(!f.font(style, StandardCharsets.US_ASCII).isStroked());
    }

    @Test
    void koreanIsInTheBigFont(@TempDir Path dir) throws IOException {
        Files.write(dir.resolve("a.shx"), shapes("shapes 1.0", 65, 0x34, 2, 0x50, 0));
        Map<Integer, int[]> m = new LinkedHashMap<>();
        m.put(0, new int[] {20, 0, 2, 0});
        m.put(0xB0A1, new int[] {0x44, 2, 0x80, 0});                         // U+AC00 in code page 949
        Files.write(dir.resolve("whgtxt.shx"), bigfont(m));
        TextFont f = new FontFolders(Collections.singletonList(dir)).font("a", "whgtxt", StandardCharsets.US_ASCII);
        assertEquals(8 / 20.0 + 5 / 10.0, f.width("\uAC00A"), 1e-9);
    }

    @Test
    void textIsDrawnWithStrokesAndAlignedByThem(@TempDir Path dir) throws IOException {
        // 1 to the right, a line of 4 up, then 5 without the pen
        Files.write(dir.resolve("a.shx"), shapes("shapes 1.0", 65, 2, 0x10, 1, 0x44, 2, 0x50, 0));
        Drawing d = new Drawing();
        TextStyle style = new TextStyle();
        style.fontFile = "a";
        style.widthFactor = 2.0;
        d.textStyles.put(5L, style);
        Text t = new Text();
        t.insertion = t.alignment = new double[2];
        t.height = 100;
        t.hAlign = 2;
        t.color = 1;
        t.styleHandle = 5;
        t.text = "AA";
        d.modelSpace.add(t);
        Renderer r = new Renderer();
        r.scale = 1;
        assertFalse(r.renderSvg(d).contains("stroke=\"#ff0000\""), "no folder: a system font");
        r.fontFolders.add(dir);
        String svg = r.renderSvg(d);
        assertTrue(svg.contains("d=\"M20 60L20 20M80 60L80 20\" fill=\"none\" stroke=\"#ff0000\""), svg);

        MText m = new MText();
        m.insertion = new double[3];
        m.xAxis = new double[] {1, 0, 0};
        m.height = 100;
        m.attachment = 1;
        m.color = 1;
        m.styleHandle = 5;
        m.text = "AA";
        d.modelSpace.set(0, m);
        svg = r.renderSvg(d);
        assertTrue(svg.contains("M20 60L20 20M140 60L140 20"), svg);       // the width factor of the style
        m.text = "{\\fArial|b0;AA}";
        assertFalse(r.renderSvg(d).contains("stroke=\"#ff0000\""));
    }

    @Test
    void linesAreBrokenByTheirInk(@TempDir Path dir) throws IOException {
        // a letter is 4 wide in a cell of 6, a space 6
        Map<Integer, int[]> m = new LinkedHashMap<>();
        m.put(0, new int[] {10, 2, 0, 0, 0, 0});
        m.put(32, new int[] {2, 0x60, 0});
        m.put(65, new int[] {0x40, 2, 0x20, 0});
        Files.write(dir.resolve("a.shx"), unifont(m));
        TextFont f = new FontFolders(Collections.singletonList(dir)).font("a", "", StandardCharsets.US_ASCII);
        assertEquals(0, paragraph(f, "A A", 16.1).getBounds2D().getHeight(), 1e-9);
        assertEquals(10 * 5.0 / 3, paragraph(f, "A A", 15.9).getBounds2D().getHeight(), 1e-9);
    }

    private static java.awt.Shape paragraph(TextFont f, String s, double width) {
        List<MTextLayout.Piece> p = MTextLayout.layout(f, (n, b, x, y, z) -> null, s, 10, 1, 0, 1, width, 1, 1);
        assertEquals(1, p.size());
        return p.get(0).path;
    }

    // --- making fonts ---

    private static byte[] shapes(String kind, int number, int... codes) {
        ByteArrayOutputStream b = start(kind);
        u16(b, 0, number, 2, 0, HEAD.length + 2, number, codes.length + 2);
        shape(b, HEAD);
        shape(b, codes);
        b.write('E');
        b.write('O');
        b.write('F');
        return b.toByteArray();
    }

    private static byte[] unifont(Map<Integer, int[]> shapes) {
        ByteArrayOutputStream b = start("unifont 1.0");
        u16(b, shapes.size());
        shapes.forEach((n, codes) -> {
            u16(b, n, codes.length + 2);
            shape(b, codes);
        });
        return b.toByteArray();
    }

    private static byte[] bigfont(Map<Integer, int[]> shapes) {
        ByteArrayOutputStream b = start("bigfont 1.0");
        u16(b, 8, shapes.size() + 1, 1, 0xA1, 0xFE);
        int at = b.size() + 8 * (shapes.size() + 1);
        u16(b, 0, 0, 0, 0);                                                 // an unused entry
        ByteArrayOutputStream data = new ByteArrayOutputStream();
        for (Map.Entry<Integer, int[]> e : shapes.entrySet()) {
            u16(b, e.getKey(), e.getValue().length + 2, at + data.size(), 0);
            shape(data, e.getValue());
        }
        b.write(data.toByteArray(), 0, data.size());
        return b.toByteArray();
    }

    private static ByteArrayOutputStream start(String kind) {
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        byte[] s = ("AutoCAD-86 " + kind + "\r\n\u001a").getBytes(StandardCharsets.US_ASCII);
        b.write(s, 0, s.length);
        return b;
    }

    private static void u16(ByteArrayOutputStream b, int... values) {
        for (int v : values) {
            b.write(v);
            b.write(v >> 8);
        }
    }

    private static void shape(ByteArrayOutputStream b, int... codes) {
        b.write('n');
        b.write(0);
        for (int c : codes) b.write(c);
    }

    private static Rectangle2D bounds(ShxFont.Glyph g) {
        return new java.awt.geom.Area(new java.awt.BasicStroke(0.001f).createStrokedShape(g.path)).getBounds2D();
    }

    private static String text(ShxFont.Glyph g) {
        StringBuilder s = new StringBuilder();
        double[] p = new double[6];
        for (PathIterator it = g.path.getPathIterator(null); !it.isDone(); it.next()) {
            s.append(it.currentSegment(p) == PathIterator.SEG_MOVETO ? 'M' : 'L')
             .append(VectorCanvas.num(p[0])).append(',').append(VectorCanvas.num(p[1])).append(' ');
        }
        return s.toString();
    }
}
