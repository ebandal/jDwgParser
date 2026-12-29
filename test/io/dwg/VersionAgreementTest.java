package io.dwg;

import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.File;
import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import io.dwg.render.tool.VersionCompare;

/**
 * The samples hold the same drawings saved in several DWG versions. R2000 is verified against the reference
 * reader, so a file of another version is right when it renders like its R2000 counterpart.
 */
class VersionAgreementTest {
    @BeforeAll
    static void samplesArePresent() {
        Samples.assumePresent();
    }

    private static final File SAMPLES = Samples.DIR;

    /** files whose content differs from the R2000 file, not only their version */
    private static final Set<String> DIFFERENT_CONTENT = new java.util.HashSet<>(java.util.Arrays.asList(
            "2010/Leader.dwg",       // has one leader more than the other versions
            "2018/Helix.dwg"));      // stored with fewer points: see helixOfR2018IsTheSameCurve

    @Test
    void r14() {
        check("r14");
    }

    @Test
    void r2004() {
        check("2004");
    }

    @Test
    void r2007() {
        check("2007");
    }

    @Test
    void r2010() {
        check("2010");
    }

    @Test
    void r2013() {
        check("2013");
    }

    @Test
    void r2018() {
        check("2018");
    }

    /** The graphics stored with the HELIX are 158 points along the curve that the other versions have 192 of. */
    @Test
    void helixOfR2018IsTheSameCurve() throws Exception {
        java.util.List<double[]> expected = helix("2000"), actual = helix("2018");
        assertTrue(actual.size() > 100, "points: " + actual.size());
        org.junit.jupiter.api.Assertions.assertArrayEquals(expected.get(0), actual.get(0), 1e-9);
        org.junit.jupiter.api.Assertions.assertArrayEquals(expected.get(expected.size() - 1), actual.get(actual.size() - 1), 1e-9);
        for (double[] p : actual) {
            double nearest = Double.MAX_VALUE;
            for (int i = 0; i + 1 < expected.size(); i++) {
                double[] a = expected.get(i), b = expected.get(i + 1);
                nearest = Math.min(nearest, java.awt.geom.Line2D.ptSegDist(a[0], a[1], b[0], b[1], p[0], p[1]));
            }
            assertTrue(nearest < 0.05, "a point " + nearest + " off the curve");     // of a curve 13 wide
        }
    }

    private static java.util.List<double[]> helix(String version) throws Exception {
        io.dwg.render.model.Drawing d = io.dwg.render.DocumentDrawing.from(io.dwg.api.DwgReader.defaultReader()
                .open(new File(SAMPLES, version + "/Helix.dwg").toPath()));
        io.dwg.render.model.entity.Compound e = (io.dwg.render.model.entity.Compound) d.modelSpace.get(0);
        return ((io.dwg.render.model.entity.Polyline) e.parts.get(0)).points;
    }

    /** R13 has no LWPOLYLINE and stores hatches as single lines, so a few pixels of anti-aliasing differ. */
    @Test
    void r13() {
        List<VersionCompare.Result> results = VersionCompare.compareVersion(SAMPLES, "r13");
        assertTrue(!results.isEmpty(), "no R13 sample");
        for (VersionCompare.Result r : results) {
            assertNull(r.error, r.name);
            assertTrue(r.differentPixels >= 0 && r.differentPixels <= r.pixels / 10_000,
                    "r13/" + r.name + " : " + r.differentPixels + " of " + r.pixels + " pixels differ " + r.differences);
        }
    }

    private static void check(String version) {
        List<VersionCompare.Result> results = VersionCompare.compareVersion(SAMPLES, version);
        assertTrue(results.size() >= 3, "too few " + version + " samples : " + results.size());
        for (VersionCompare.Result r : results) {
            assertNull(r.error, version + "/" + r.name);
            if (DIFFERENT_CONTENT.contains(version + "/" + r.name)) {
                continue;
            }
            assertTrue(r.identical(), version + "/" + r.name + " renders differently from R2000 ("
                    + r.differentPixels + " pixels) " + r.differences);
        }
    }
}
