package io.dwg.sections.objects;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.File;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

import io.dwg.api.DwgDocument;
import io.dwg.api.DwgFileWriter;
import io.dwg.api.DwgReader;
import io.dwg.core.io.BitWriter;
import io.dwg.core.version.DwgVersion;
import io.dwg.entities.AbstractDwgObject;
import io.dwg.entities.DwgObject;

/**
 * {@link VisualStyleFields}: every visual style of the samples reads field by field and writes
 * back to the same bits; written into another version, AutoCAD's copies of the samples give the
 * visual styles of AutoCAD's copy there.
 */
class VisualStyleFieldsTest {

    @Test
    void everyVisualStyleOfTheSamplesIsReadAndWrittenAgainAsItWas() throws Exception {
        File samples = new File(System.getProperty("dwg.samples", "samples"));
        Assumptions.assumeTrue(samples.isDirectory(), "no samples");
        int n = 0;
        java.util.Set<String> failed = new java.util.TreeSet<>();
        for (String dir : new String[] {"2000", "2004", "2007", "2010", "2013", "2018"}) {
            for (File f : new File(samples, dir).listFiles()) {
                if (!f.getName().endsWith(".dwg")) {
                    continue;
                }
                DwgDocument d = DwgReader.defaultReader().open(Files.readAllBytes(f.toPath()));
                java.nio.charset.Charset cs = io.dwg.core.util.DwgStringDecoder.charsetForDwgCodePage(d.codePage());
                for (DwgObject o : d.objectMap().values()) {
                    if (!"VISUALSTYLE".equals(io.dwg.entities.concrete.DwgGenericEntity.classNameOf(o))
                            && !"VISUALSTYLE".equals(o.objectType().name())) {
                        continue;
                    }
                    AbstractDwgObject x = (AbstractDwgObject) o;
                    ProxyWrapper.Parts p = ProxyWrapper.parse(x.rawData(), d.version(), x.rawHandleStreamBits(), o.handle());
                    VisualStyleFields fields = VisualStyleFields.read(x.rawData(), p, d.version(), cs);
                    BitWriter w = new BitWriter(d.version());
                    w.setTextCharset(cs);
                    ObjectWriteContext c = new ObjectWriteContext(new java.util.HashMap<>(), d.codePage(), cs);
                    fields.write(d.version(), w, c);
                    String written = bits(w.toByteArray(), 0, w.position());
                    String data = bits(x.rawData(), p.dataFrom, p.dataTo);
                    try {
                    if (d.version().usesUnicode()) {
                        assertEquals(data, written, f.getName() + " " + Long.toHexString(o.handle()));
                        List<String> texts = new ArrayList<>();
                        texts.add(fields.description);
                        texts.addAll(fields.moreTexts);
                        assertEquals(texts, fields.texts(d.version(), d.version()), f.getName());
                    } else {
                        // the fields after the description; the description as a text (a drawing not
                        // written by AutoCAD, PolyLine2D.dwg, has its texts without the null AutoCAD ends them with)
                        io.dwg.core.io.BitStreamReader r = new io.dwg.core.io.BitStreamReader(
                                new io.dwg.core.io.ByteBufferBitInput(x.rawData()), d.version());
                        r.setTextCharset(cs);
                        r.seek(p.dataFrom);
                        String description = r.readText();
                        io.dwg.core.io.BitStreamReader q = new io.dwg.core.io.BitStreamReader(
                                new io.dwg.core.io.ByteBufferBitInput(w.toByteArray()), d.version());
                        q.setTextCharset(cs);
                        assertEquals(description, q.readText(), f.getName());
                        assertEquals(bits(x.rawData(), r.position(), p.dataTo), bits(w.toByteArray(), q.position(), w.position()),
                                f.getName() + " " + Long.toHexString(o.handle()));
                    }
                    } catch (org.opentest4j.AssertionFailedError e) {
                        failed.add(dir + "/" + f.getName());
                    }
                    n++;
                }
            }
        }
        // PolyLine2D.dwg was not written by AutoCAD: its values are coded in other forms (the
        // same values, read back), and its texts lack the null; all the others are as they were
        assertEquals(java.util.Collections.singleton("2000/PolyLine2D.dwg"), failed);
        assertTrue(n > 2000, "only " + n);
    }

    /** Down from R2010 and from R2004 to R2000, AutoCAD's copies (dwg/autocad-saveas) give AutoCAD's visual styles. */
    @Test
    void visualStylesAreWrittenAsAutoCADWritesThem() throws Exception {
        File copies = new File(System.getProperty("dwg.autocadCopies", "dwg/autocad-saveas"));
        Assumptions.assumeTrue(copies.isDirectory(), "no AutoCAD copies at " + copies);
        for (String[] c : new String[][] {{"2010", "2007"}, {"2004", "2000"}, {"2018", "2004"}, {"2007", "2004"}}) {
            int[] n = compare(copies, c[0], c[1]);
            assertTrue(n[0] > 0 && n[0] == n[2] && n[1] == 0, String.join("->", c) + " same/missing/all " + java.util.Arrays.toString(n));
        }
    }

    private static int[] compare(File copies, String from, String to) throws Exception {
        DwgVersion v = DwgVersion.valueOf("R" + to);
        int same = 0;
        int missing = 0;
        int all = 0;
        for (File f : new File(copies, from).listFiles()) {
            File g = new File(copies, to + "/" + f.getName());
            if (!g.isFile() || !f.getName().endsWith(".dwg")) {
                continue;
            }
            DwgDocument od = DwgReader.defaultReader().open(new DwgFileWriter(v).write(
                    DwgReader.defaultReader().open(Files.readAllBytes(f.toPath()))));
            DwgDocument td = DwgReader.defaultReader().open(Files.readAllBytes(g.toPath()));
            for (DwgObject o : td.objectMap().values()) {
                if (!"VISUALSTYLE".equals(io.dwg.entities.concrete.DwgGenericEntity.classNameOf(o))
                        && !"VISUALSTYLE".equals(o.objectType().name())) {
                    continue;
                }
                all++;
                DwgObject x = od.objectMap().get(o.handle());
                if (x == null) {
                    missing++;
                } else if (own(x, v).equals(own(o, v))) {
                    same++;
                }
            }
        }
        return new int[] {same, missing, all};
    }

    private static String own(DwgObject o, DwgVersion v) {
        byte[] raw = ((AbstractDwgObject) o).rawData();
        ProxyWrapper.Parts p = ProxyWrapper.parts(o, v);
        return bits(raw, p.dataFrom, p.dataTo) + "|" + (p.stringsFrom < 0 ? "" : bits(raw, p.stringsFrom, p.stringsTo))
                + "|" + bits(raw, p.handlesFrom, p.handlesTo);
    }

    private static String bits(byte[] b, long from, long to) {
        StringBuilder s = new StringBuilder();
        for (long i = from; i < to; i++) {
            s.append((b[(int) (i >>> 3)] >>> (7 - (i & 7))) & 1);
        }
        return s.toString();
    }
}
