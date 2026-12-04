package io.dwg.sections.objects;

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.File;
import java.nio.file.Files;
import java.util.Arrays;

import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

import io.dwg.api.DwgDocument;
import io.dwg.api.DwgFileWriter;
import io.dwg.api.DwgReader;
import io.dwg.core.version.DwgVersion;
import io.dwg.entities.AbstractDwgObject;
import io.dwg.entities.DwgObject;

/**
 * Classes of the measured table of {@link OwnData} go between the versions of the same data as
 * AutoCAD writes them: AutoCAD's copy of a drawing in one version, written by this library into
 * another, has every object of the class that AutoCAD's copy in that version has, with the same
 * own data, texts and own handles. The copies (dwg/autocad-saveas, or -Ddwg.autocadCopies) are
 * not in git; without them the test is skipped.
 */
class SameDataTableTest {

    @Test
    void classesOfTheTableAreWrittenAsAutoCADWritesThem() throws Exception {
        File copies = new File(System.getProperty("dwg.autocadCopies", "dwg/autocad-saveas"));
        Assumptions.assumeTrue(copies.isDirectory(), "no AutoCAD copies at " + copies);
        String[][] cases = {
            {"SORTENTSTABLE", "2000", "2018"}, {"SORTENTSTABLE", "2018", "2004"},
            {"DIMASSOC", "2007", "2010"}, {"DIMASSOC", "2018", "2007"},
            {"ACDBASSOCNETWORK", "2010", "2007"}, {"ACDBASSOCDEPENDENCY", "2018", "2013"},
            {"ACSH_HISTORY_CLASS", "2018", "2013"}, {"ACSH_FILLET_CLASS", "2013", "2018"},
            {"PDFUNDERLAY", "2007", "2018"}, {"SUN", "2004", "2007"},
            {"BLOCKVISIBILITYPARAMETER", "2007", "2010"}, {"ACAD_EVALUATION_GRAPH", "2000", "2004"},
            {"ACAD_MATERIAL", "2013", "2010"}, {"ACDBSECTIONVIEWSTYLE", "2007", "2010"},
        };
        for (String[] c : cases) {
            assertTrue(OwnData.sameData(c[0], DwgVersion.valueOf("R" + c[1]), DwgVersion.valueOf("R" + c[2])), c[0]);
            int[] n = compare(copies, c[0], c[1], c[2]);
            assertTrue(n[0] > 0 && n[0] == n[2] && n[1] == 0, String.join(" ", c) + " same/missing/all " + Arrays.toString(n));
        }
    }

    /** Objects of {@code cls} in AutoCAD's {@code to} copies: with our own data the same, missing from ours, all. */
    private static int[] compare(File copies, String cls, String from, String to) throws Exception {
        DwgVersion v = DwgVersion.valueOf("R" + to);
        int same = 0;
        int missing = 0;
        int all = 0;
        for (File f : new File(copies, from).listFiles()) {
            File g = new File(copies, to + "/" + f.getName());
            if (!g.isFile() || !f.getName().endsWith(".dwg")) {
                continue;
            }
            DwgDocument sd = DwgReader.defaultReader().open(Files.readAllBytes(f.toPath()));
            if (sd.objectMap().values().stream().noneMatch(o -> is(o, cls))) {
                continue;
            }
            DwgDocument od = DwgReader.defaultReader().open(new DwgFileWriter(v).write(sd));
            DwgDocument td = DwgReader.defaultReader().open(Files.readAllBytes(g.toPath()));
            for (DwgObject o : td.objectMap().values()) {
                if (!is(o, cls)) {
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

    private static boolean is(DwgObject o, String cls) {
        return cls.equals(io.dwg.entities.concrete.DwgGenericEntity.classNameOf(o)) || cls.equals(o.objectType().name());
    }

    /** The own data, texts and own handles of {@code o}, as bits. */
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
