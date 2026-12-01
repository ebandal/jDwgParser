package io.dwg.sections.objects;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

import io.dwg.api.DwgDocument;
import io.dwg.api.DwgReader;
import io.dwg.core.util.DwgStringDecoder;
import io.dwg.entities.AbstractDwgEntity;
import io.dwg.entities.DwgObject;

/**
 * {@link ProxyGraphics}: the graphics of the samples' entities saved by AutoCAD on both sides of
 * R2007 (R2004 and R2007 copies, R2013 and R2004 copies of the same drawings) convert to those of
 * AutoCAD's copy, chunk for chunk; only the padding bytes may differ (AutoCAD leaves other bytes
 * than zeros there).
 */
class ProxyGraphicsTest {

    @Test
    void graphicsConvertToThoseOfAutoCADsCopies() throws Exception {
        String dir = System.getProperty("dwg.samples");
        File samples = new File(dir == null || dir.isEmpty() ? "samples" : dir);
        Assumptions.assumeTrue(samples.isDirectory(), "no samples");
        int texts = 0;
        int compared = 0;
        for (String[] p : new String[][] {{"2004", "2007"}, {"2007", "2004"}, {"2013", "2004"}}) {
            List<File[]> pairs = new ArrayList<>();
            File[] fs = new File(samples, p[0]).listFiles();
            for (File f : fs == null ? new File[0] : fs) {
                File g = new File(samples, p[1] + "/" + f.getName());
                if (g.isFile()) {
                    pairs.add(new File[] {f, g});
                }
            }
            pairs.add(new File[] {new File(samples, "example_" + p[0] + ".dwg"), new File(samples, "example_" + p[1] + ".dwg")});
            for (File[] q : pairs) {
                DwgDocument x = DwgReader.defaultReader().open(Files.readAllBytes(q[0].toPath()));
                DwgDocument y = DwgReader.defaultReader().open(Files.readAllBytes(q[1].toPath()));
                for (DwgObject o : x.objectMap().values()) {
                    DwgObject r = y.objectMap().get(o.handle());
                    if (!(o instanceof AbstractDwgEntity) || !(r instanceof AbstractDwgEntity)
                            || ((AbstractDwgEntity) o).graphicData() == null || ((AbstractDwgEntity) r).graphicData() == null) {
                        continue;
                    }
                    byte[] got = ProxyGraphics.forVersion(((AbstractDwgEntity) o).graphicData(), x.version(), y.version(),
                            DwgStringDecoder.charsetForDwgCodePage(x.codePage()));
                    byte[] want = ((AbstractDwgEntity) r).graphicData();
                    String name = q[0].getName() + " " + p[0] + "->" + p[1] + " " + Long.toHexString(o.handle());
                    assertEquals(want.length, got.length, name);
                    assertEquals(chunks(want), chunks(got), name);
                    texts += chunks(got).stream().filter(c -> c.startsWith("11 ") || c.startsWith("38 ")).count();
                    compared++;
                }
            }
        }
        assertTrue(compared > 30, "only " + compared + " graphics");
        assertTrue(texts > 30, "only " + texts + " texts");
    }

    /** The chunks of graphics: their type and bytes, for texts their fields without the padding. */
    private static List<String> chunks(byte[] g) {
        List<String> out = new ArrayList<>();
        int count = le(g, 4);
        int pos = 8;
        for (int i = 0; i < count; i++) {
            int size = le(g, pos);
            int type = le(g, pos + 4);
            out.add(type + " " + (type == 11 || type == 38 ? text(g, pos + 8, type == 38) : hex(g, pos + 8, pos + size)));
            pos += size;
        }
        return out;
    }

    private static String text(byte[] g, int p, boolean unicode) {
        StringBuilder b = new StringBuilder(hex(g, p, p + 72));
        int[] at = {p + 72};
        b.append(' ').append(string(g, at, unicode)).append(' ').append(hex(g, at[0], at[0] + 60));
        at[0] += 60;
        if (unicode) {
            b.append(' ').append(hex(g, at[0], at[0] + 16));
            at[0] += 16;
            b.append(' ').append(string(g, at, true));
        }
        b.append(' ').append(string(g, at, unicode)).append(' ').append(string(g, at, unicode));
        return b.toString();
    }

    private static String string(byte[] g, int[] at, boolean unicode) {
        int s = at[0];
        int p = s;
        if (unicode) {
            while (g[p] != 0 || g[p + 1] != 0) {
                p += 2;
            }
            at[0] = (p + 2 + 3) & ~3;
            return new String(g, s, p - s, StandardCharsets.UTF_16LE);
        }
        while (g[p] != 0) {
            p++;
        }
        at[0] = (p + 1 + 3) & ~3;
        return new String(g, s, p - s, StandardCharsets.ISO_8859_1);
    }

    private static String hex(byte[] g, int a, int b) {
        StringBuilder s = new StringBuilder();
        for (int i = a; i < b; i++) {
            s.append(String.format("%02x", g[i]));
        }
        return s.toString();
    }

    private static int le(byte[] b, int i) {
        return (b[i] & 0xFF) | (b[i + 1] & 0xFF) << 8 | (b[i + 2] & 0xFF) << 16 | (b[i + 3] & 0xFF) << 24;
    }
}
