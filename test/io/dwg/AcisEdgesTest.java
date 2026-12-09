package io.dwg;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import io.dwg.acis.AcisEdges;
import io.dwg.acis.AcisReader;
import io.dwg.api.DwgDocument;
import io.dwg.api.DwgReader;
import io.dwg.entities.AbstractDwgAcisEntity;

/** The edges of the ACIS models of the samples, in SAT text (R13 to R2000) and SAB (R2004 on). */
class AcisEdgesTest {

    private static final String[] EXAMPLES = { "example_r13.dwg", "example_r14.dwg", "example_2000.dwg",
            "example_2004.dwg", "example_2007.dwg", "example_2010.dwg", "example_2013.dwg", "example_2018.dwg" };

    @BeforeAll
    static void samplesArePresent() {
        Samples.assumePresent();
    }

    /**
     * The example drawing saved in every version holds the same models: SAT 106 and 400 and SAB
     * from 20800 (ACIS BinaryFile) to 22300 (ASM BinaryFile4) give the same edges.
     */
    @Test
    void sameEdgesInEveryVersion() throws Exception {
        Map<String, String> first = null;
        for (String file : EXAMPLES) {
            Map<String, String> edges = new TreeMap<>();
            for (AbstractDwgAcisEntity e : acis(file)) {
                List<double[][]> lines = edges(e);
                assertTrue(!lines.isEmpty(), file + " " + Long.toHexString(e.handle()));
                edges.put(Long.toHexString(e.handle()), summary(lines));
            }
            assertEquals(3, edges.size(), file);
            if (first == null) {
                first = edges;
            } else {
                assertEquals(first, edges, file);
            }
        }
    }

    /** The R2000 region is a rectangle: four straight edges between its corners. */
    @Test
    void regionIsItsOutline() throws Exception {
        AbstractDwgAcisEntity region = acis("example_2000.dwg").stream().filter(e -> e.handle() == 0x176)
                .findFirst().get();
        List<double[][]> lines = edges(region);
        assertEquals(4, lines.size());
        for (double[][] l : lines) {
            assertEquals(2, l.length);
            for (double[] p : l) {
                assertTrue(Math.abs(p[0] + 6836.331483613787) < 1e-6 || Math.abs(p[0] + 3632.0418544487547) < 1e-6);
                assertTrue(Math.abs(p[1] - 3983.339979056662) < 1e-6 || Math.abs(p[1] + 45.80779034293664) < 1e-6);
            }
        }
    }

    /** All 58 models of a drawing with planes, cylinders, cones and fillets are read. */
    @Test
    void everyModelOfAnR2007DrawingIsRead() throws Exception {
        int models = 0;
        int edges = 0;
        for (AbstractDwgAcisEntity e : acis("2007/ATMOS-DC22S.dwg")) {
            AcisEdges a = AcisEdges.of(AcisReader.sab(e.sabData()));
            models++;
            edges += a.polylines().size();
            assertEquals(0, a.chords(), Long.toHexString(e.handle()));
        }
        assertEquals(58, models);
        assertEquals(725, edges);
    }

    private static String summary(List<double[][]> lines) {
        List<String> ends = new ArrayList<>();
        for (double[][] l : lines) {
            ends.add(String.format("%.6f %.6f %.6f / %.6f %.6f %.6f / %d", l[0][0], l[0][1], l[0][2],
                    l[l.length - 1][0], l[l.length - 1][1], l[l.length - 1][2], l.length));
        }
        java.util.Collections.sort(ends);
        return String.join("\n", ends).replace("-0.000000", "0.000000");
    }

    private static List<double[][]> edges(AbstractDwgAcisEntity e) {
        AcisReader.Model m = e.sabData() != null ? AcisReader.sab(e.sabData()) : AcisReader.sat(e.satText());
        return AcisEdges.of(m).polylines();
    }

    private static List<AbstractDwgAcisEntity> acis(String file) throws Exception {
        DwgDocument doc = DwgReader.defaultReader().open(Paths.get(Samples.path(file)));
        return doc.objects(AbstractDwgAcisEntity.class);
    }
}
