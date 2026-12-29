package io.dwg.render;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.geom.Rectangle2D;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import io.dwg.render.model.TextStyle;

/** TrueType fonts, with fonts made here: A is a box 400 wide and 500 high, g a box from -100 to 300, of 1000 units. */
class TrueTypeFontTest {

    private static FontFolders folder(Path dir) {
        return new FontFolders(Collections.singletonList(dir));
    }

    @Test
    void theTextHeightIsThatOfTheLetterA(@TempDir Path dir) throws IOException {
        Files.write(dir.resolve("box.ttf"), font("Box", 0, 600, false));
        TextFont f = folder(dir).trueType("box", "", false, false);
        assertFalse(f.isStroked());
        Rectangle2D a = f.outline("A").getBounds2D();
        assertEquals(1.0, a.getMaxY(), 1e-3);
        assertEquals(0.2, a.getMinX(), 1e-3);
        assertEquals(1.0, a.getMaxX(), 1e-3);
        assertEquals(2.4, f.width("AA"), 1e-3);
        assertEquals(0.2, f.below(), 1e-3);
        assertEquals(0.6 / 0.5, f.tracking("A", 2), 1e-3);
    }

    @Test
    void lettersOfASymbolFontAndMissingOnes(@TempDir Path dir) throws IOException {
        Files.write(dir.resolve("box.ttf"), font("Box", 0, 600, true));
        TextFont f = folder(dir).trueType("Box", "", false, false);
        assertEquals(1.0, f.outline("A").getBounds2D().getMaxY(), 1e-3);
        assertEquals(1.2 + TextFont.SYSTEM.width("B"), f.width("AB"), 1e-3);
        assertTrue(f.width("\uD55C") > 0);
    }

    @Test
    void familiesStylesAndFiles(@TempDir Path dir) throws IOException {
        Files.write(dir.resolve("One.TTF"), font("Box", 0, 600, false));
        Files.write(dir.resolve("two.ttf"), font("Box", 1, 700, false));
        Files.write(dir.resolve("bad.ttf"), new byte[] {0, 1, 0, 0, 0, 50, 1});
        Files.write(dir.resolve("empty.ttf"), new byte[0]);
        TrueTypeFonts t = new TrueTypeFonts(Collections.singletonList(dir), 1);
        assertEquals("One.TTF", t.byFamily("BOX", false, false).file.getFileName().toString());
        assertEquals("two.ttf", t.byFamily("@Box", true, true).file.getFileName().toString());
        assertNull(t.byFamily("Other", false, false));
        assertNull(t.byFamily("", false, false));
        assertEquals("two.ttf", t.byFile("C:\\Fonts\\TWO.ttf").file.getFileName().toString());
        assertNotNull(t.byFile("two"));
        assertNull(t.byFile("bad.ttf"));
        assertNull(t.byFile("empty.ttf"));

        FontFolders f = folder(dir);
        TextStyle s = new TextStyle();
        s.fontFile = "two.ttf";
        assertEquals(1.4, f.font(s, StandardCharsets.US_ASCII).width("A"), 1e-3);
        s.fontFamily = "Box";
        assertEquals(1.2, f.font(s, StandardCharsets.US_ASCII).width("A"), 1e-3);
        s.bold = true;
        assertEquals(1.4, f.font(s, StandardCharsets.US_ASCII).width("A"), 1e-3);
        s.fontFamily = "Unknown";
        assertEquals(1.4, f.font(s, StandardCharsets.US_ASCII).width("A"), 1e-3);
        s.fontFile = "unknown.ttf";
        assertSame(TextFont.system(true, false), f.font(s, StandardCharsets.US_ASCII));
    }

    @Test
    void theFontsOfACollection(@TempDir Path dir) throws IOException {
        byte[] a = font("First", 0, 600, false), b = font("Second", 0, 800, false);
        ByteBuffer c = ByteBuffer.allocate(20 + a.length + b.length);
        c.putInt(0x74746366).putInt(0x10000).putInt(2).putInt(20).putInt(20 + a.length);
        c.put(moved(a, 20)).put(moved(b, 20 + a.length));
        Files.write(dir.resolve("two.ttc"), c.array());
        FontFolders f = folder(dir);
        assertEquals(1.2, f.trueType("First", "", false, false).width("A"), 1e-3);
        assertEquals(1.6, f.trueType("Second", "", false, false).width("A"), 1e-3);
    }

    @Test
    void damagedFilesAreFontsNotFound(@TempDir Path dir) throws IOException {
        byte[] good = font("Box", 0, 600, false);
        java.util.Random r = new java.util.Random(5);
        for (int i = 0; i < 300; i++) {
            byte[] b = Arrays.copyOf(good, i % 3 == 0 ? r.nextInt(good.length) : good.length);
            for (int k = 0; k < 3 && b.length > 0; k++) {
                b[r.nextInt(Math.min(b.length, 400))] = (byte) r.nextInt(256);
            }
            Path p = dir.resolve("x" + i + ".ttf");
            Files.write(p, b);
            try {
                for (TrueTypeFonts.Face f : TrueTypeFonts.read(p)) {
                    assertNotNull(f.families);
                }
            } catch (IOException | RuntimeException e) {
                // the finder takes these as a file without fonts
            }
        }
        assertNull(new TrueTypeFonts(Collections.singletonList(dir), 1).byFamily("Nothing", false, false));
    }

    // --- making fonts ---

    private static byte[] moved(byte[] font, int by) {
        ByteBuffer b = ByteBuffer.wrap(font.clone());
        for (int i = 0; i < b.getShort(4); i++) {
            b.putInt(12 + 16 * i + 8, b.getInt(12 + 16 * i + 8) + by);
        }
        return b.array();
    }

    private static byte[] shorts(int... v) {
        ByteBuffer b = ByteBuffer.allocate(2 * v.length);
        for (int x : v) {
            b.putShort((short) x);
        }
        return b.array();
    }

    private static byte[] box(int x0, int y0, int x1, int y1) {
        ByteBuffer b = ByteBuffer.allocate(36);
        b.put(shorts(1, x0, y0, x1, y1, 3, 0));
        b.put(new byte[] {1, 1, 1, 1});
        b.put(shorts(x0, 0, x1 - x0, 0, y0, y1 - y0, 0, y0 - y1));
        return Arrays.copyOf(b.array(), 36);
    }

    /** Glyphs: 0 nothing, 1 A, 2 g; {@code style} 1 is bold. */
    private static byte[] font(String family, int style, int advance, boolean symbol) {
        int up = symbol ? 0xF000 : 0;
        Map<String, byte[]> t = new LinkedHashMap<>();
        byte[] os2 = new byte[96];
        ByteBuffer o = ByteBuffer.wrap(os2);
        o.putShort(0, (short) 3).putShort(2, (short) 600).putShort(4, (short) (style == 1 ? 700 : 400)).putShort(6, (short) 5);
        o.putShort(62, (short) (style == 1 ? 0x20 : 0x40));
        o.putShort(68, (short) 800).putShort(70, (short) -200).putShort(74, (short) 800).putShort(76, (short) 200);
        t.put("OS/2", os2);
        t.put("cmap", shorts(0, 1, 3, symbol ? 0 : 1, 0, 12,
                4, 40, 0, 6, 4, 1, 2, up + 'A', up + 'g', 0xFFFF, 0, up + 'A', up + 'g', 0xFFFF,
                1 - up - 'A', 2 - up - 'g', 1, 0, 0, 0));
        ByteBuffer glyf = ByteBuffer.allocate(72);
        glyf.put(box(100, 0, 500, 500)).put(box(100, -100, 500, 300));
        t.put("glyf", glyf.array());
        ByteBuffer head = ByteBuffer.allocate(54);
        head.putInt(0x10000).putInt(0x10000).putInt(0).putInt(0x5F0F3CF5).putShort((short) 0).putShort((short) 1000);
        head.putLong(0).putLong(0).put(shorts(100, -100, 500, 500, style, 8, 2, 0, 0));
        t.put("head", head.array());
        t.put("hhea", shorts(1, 0, 800, -200, 0, advance, 100, 100, 500, 1, 0, 0, 0, 0, 0, 0, 0, 3));
        t.put("hmtx", shorts(advance, 0, advance, 100, advance, 100));
        t.put("loca", shorts(0, 0, 18, 36));
        t.put("maxp", shorts(1, 0, 3, 4, 1, 0, 0, 2, 0, 0, 0, 0, 0, 0, 0, 0));
        byte[] name = family.getBytes(StandardCharsets.UTF_16BE), sub = (style == 1 ? "Bold" : "Regular").getBytes(StandardCharsets.UTF_16BE);
        String full = family + (style == 1 ? " Bold" : "");
        byte[] all = full.getBytes(StandardCharsets.UTF_16BE), ps = full.replace(' ', '-').getBytes(StandardCharsets.UTF_16BE);
        List<byte[]> texts = Arrays.asList(name, sub, all, ps);
        int[] ids = {1, 2, 4, 6};
        ByteBuffer n = ByteBuffer.allocate(6 + 48 + name.length + sub.length + all.length + ps.length);
        n.put(shorts(0, 4, 54));
        int at = 0;
        for (int i = 0; i < 4; i++) {
            n.put(shorts(3, 1, 0x409, ids[i], texts.get(i).length, at));
            at += texts.get(i).length;
        }
        texts.forEach(n::put);
        t.put("name", n.array());
        t.put("post", shorts(3, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0));

        int size = 12 + 16 * t.size();
        List<byte[]> parts = new ArrayList<>(t.values());
        for (byte[] p : parts) {
            size += p.length + 3 & ~3;
        }
        ByteBuffer f = ByteBuffer.allocate(size);
        f.putInt(0x10000).put(shorts(t.size(), 128, 3, 16 * t.size() - 128));
        int offset = 12 + 16 * t.size(), i = 0;
        for (Map.Entry<String, byte[]> e : t.entrySet()) {
            f.position(12 + 16 * i++);
            f.put(e.getKey().getBytes(StandardCharsets.ISO_8859_1)).putInt(sum(e.getValue())).putInt(offset).putInt(e.getValue().length);
            f.position(offset);
            f.put(e.getValue());
            offset += e.getValue().length + 3 & ~3;
        }
        return f.array();
    }

    private static int sum(byte[] table) {
        ByteBuffer b = ByteBuffer.wrap(Arrays.copyOf(table, table.length + 3 & ~3));
        int s = 0;
        while (b.hasRemaining()) {
            s += b.getInt();
        }
        return s;
    }
}
