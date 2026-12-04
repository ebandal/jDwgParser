package io.dwg;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.File;
import java.nio.file.Files;
import java.util.Arrays;

import org.junit.jupiter.api.Test;

import io.dwg.api.DwgDocument;
import io.dwg.api.DwgFileWriter;
import io.dwg.api.DwgReader;
import io.dwg.core.version.DwgVersion;
import io.dwg.entities.DwgObject;
import io.dwg.tools.ObjectRoundTrip;

/**
 * ACAD_MATERIAL objects saved into another version (io.dwg.sections.objects.OwnData): between
 * the forms of R2000-R2004 (texts in the data) and R2007+ (texts in the string stream, fields
 * added at the end) they are written, and come out as AutoCAD's copies of the samples have them.
 */
class MaterialConversionTest {

    @Test
    void materialsAreWrittenAsAutoCADWritesThem() throws Exception {
        Samples.assumePresent();
        assertEquals(51, same("ACAD_MATERIAL", "2007", "2004", DwgVersion.R2004)[0]);
        assertEquals(51, same("ACAD_MATERIAL", "2013", "2004", DwgVersion.R2004)[0]);
        int[] up = same("ACAD_MATERIAL", "2004", "2007", DwgVersion.R2007);
        assertTrue(up[0] >= 49 && up[1] == 0, Arrays.toString(up));
        int[] up2010 = same("ACAD_MATERIAL", "2000", "2010", DwgVersion.R2010);
        assertTrue(up2010[0] >= 50 && up2010[1] == 0, Arrays.toString(up2010));
    }

    /**
     * Objects of classes whose own data is the same in some versions go between them as they are:
     * VISUALSTYLE R2013-R2018, ACDBSECTIONVIEWSTYLE R2007-R2013 (all of them, but the visual
     * styles of two drawings, whose common data differs in one bit).
     */
    @Test
    void objectsOfTheSameDataGoBetweenTheirVersions() throws Exception {
        Samples.assumePresent();
        int[] vs = same("VISUALSTYLE", "2013", "2018", DwgVersion.R2018);
        assertTrue(vs[0] >= 360 && vs[1] == 0, Arrays.toString(vs));
        int[] sv = same("ACDBSECTIONVIEWSTYLE", "2007", "2013", DwgVersion.R2013);
        assertTrue(sv[0] == 17 && sv[1] == 0, Arrays.toString(sv));
    }

    /**
     * Visual styles go between R2004 and R2007, and R2010 and R2013+, by the steps of
     * io.dwg.sections.objects.OwnData: none of the drawing's is left out.
     */
    @Test
    void visualStylesGoBetweenR2004AndR2007AndR2010AndR2013() throws Exception {
        Samples.assumePresent();
        for (String[] pair : new String[][] {{"2004", "2007", "R2007"}, {"2007", "2004", "R2004"}, {"2010", "2013", "R2013"}, {"2018", "2010", "R2010"}}) {
            int[] n = same("VISUALSTYLE", pair[0], pair[1], DwgVersion.valueOf(pair[2]));
            assertEquals(0, n[1], Arrays.toString(pair));
        }
    }

    /**
     * The visual styles of ATMOS-DC22S (R2007) have no extended data; written into R2004 each
     * gets ACAD (1000 "AcDbSavedByObjectVersion", 1070 0), as every visual style of the R2000-R2010
     * samples has, and AutoCAD's R2004 copy of the drawing gives them.
     */
    @Test
    void visualStylesGetTheirExtendedDataBeforeR2013() throws Exception {
        Samples.assumePresent();
        File f = new File(Samples.DIR, "2007/ATMOS-DC22S.dwg");
        DwgDocument d = DwgReader.defaultReader().open(new DwgFileWriter(DwgVersion.R2004)
                .write(DwgReader.defaultReader().open(Files.readAllBytes(f.toPath()))));
        int n = 0;
        for (DwgObject o : d.objectMap().values()) {
            if ("VISUALSTYLE".equals(io.dwg.entities.concrete.DwgGenericEntity.classNameOf(o)) || "VISUALSTYLE".equals(o.objectType().name())) {
                assertEquals("[XDataRecord[code=1001, value=ACAD], XDataRecord[code=1000, value=AcDbSavedByObjectVersion], XDataRecord[code=1070, value=0]]",
                        o.xData().toString(), Long.toHexString(o.handle()));
                n++;
            }
        }
        assertEquals(16, n);
    }

    /** The helix (an entity of the same own data in R2000-R2010) is AutoCAD's, saved in any of them. */
    @Test
    void helixesGoBetweenR2000AndR2010() throws Exception {
        Samples.assumePresent();
        for (String[] pair : new String[][] {{"2010", "2007", "R2007"}, {"2007", "2000", "R2000"}, {"2000", "2010", "R2010"}, {"2004", "2007", "R2007"}}) {
            int[] n = same("HELIX", pair[0], pair[1], DwgVersion.valueOf(pair[2]));
            assertEquals(1, n[0], Arrays.toString(pair));
        }
    }

    /** Objects of a class the same as in AutoCAD's copy, and those missing from the drawing written. */
    private static int[] same(String cls, String from, String to, DwgVersion v) throws Exception {
        int same = 0;
        int missing = 0;
        for (File f : new File(Samples.DIR, from).listFiles()) {
            File g = new File(Samples.DIR, to + "/" + f.getName());
            if (!g.isFile() || !f.getName().endsWith(".dwg")) {
                continue;
            }
            byte[] ours = new DwgFileWriter(v).write(DwgReader.defaultReader().open(Files.readAllBytes(f.toPath())));
            byte[] theirs = Files.readAllBytes(g.toPath());
            DwgDocument od = DwgReader.defaultReader().open(ours);
            DwgDocument td = DwgReader.defaultReader().open(theirs);
            byte[] os = v.from(DwgVersion.R2004) ? ObjectRoundTrip.objectsSection(ours, v) : ours;
            byte[] ts = v.from(DwgVersion.R2004) ? ObjectRoundTrip.objectsSection(theirs, v) : theirs;
            for (DwgObject o : td.objectMap().values()) {
                if (!cls.equals(io.dwg.entities.concrete.DwgGenericEntity.classNameOf(o))
                        && !cls.equals(o.objectType().name())) {
                    continue;
                }
                if (!od.objectMap().containsKey(o.handle())) {
                    missing++;
                    continue;
                }
                byte[] x = ObjectRoundTrip.original(os, (int) (long) od.handleRegistry().offsetFor(o.handle()).get(), v.from(DwgVersion.R2010));
                byte[] y = ObjectRoundTrip.original(ts, (int) (long) td.handleRegistry().offsetFor(o.handle()).get(), v.from(DwgVersion.R2010));
                if (Arrays.equals(x, y)) {
                    same++;
                }
            }
        }
        return new int[] {same, missing};
    }
}
