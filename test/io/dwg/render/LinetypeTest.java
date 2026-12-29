package io.dwg.render;

import io.dwg.core.type.DwgHandleRef;
import io.dwg.core.type.Point3D;
import io.dwg.entities.AbstractDwgEntity;
import io.dwg.entities.DwgObject;
import io.dwg.entities.concrete.DwgCircle;
import io.dwg.entities.concrete.DwgLine;
import io.dwg.entities.concrete.DwgLtype;
import io.dwg.entities.concrete.DwgPolyline2D;
import io.dwg.entities.concrete.DwgShape;
import io.dwg.entities.concrete.DwgStyle;
import io.dwg.entities.concrete.DwgVertex2D;
import io.dwg.render.model.Drawing;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** The texts and shapes in a linetype, how a pattern is laid on closed lines, and SHAPE entities. */
class LinetypeTest {
    private static final long STYLE = 0x40;
    @TempDir
    Path dir;

    /** Shape 65 is a line of 4 up; the font is 10 high. */
    @BeforeEach
    void shapeFile() throws IOException {
        Files.write(dir.resolve("a.shx"), ShxFontTest.shapes("shapes 1.0", 65, 0x44, 0));
    }

    @Test
    void shapeStandsAtTheEndOfItsGap() {
        // on 20: the pattern of 10 twice, with the same dash of 3 at both ends; the gaps are 3 to 7 and 13 to 17
        List<double[]> l = lines(build(line(0, 0, 20, 0), linetype(shape(4, 2.0, 1.0, 0.5, 0.0)), style("a.shx")));
        assertLine(l, 0, 0, 3, 0);
        assertLine(l, 8, 0.5, 8, 8.5);
        assertLine(l, 18, 0.5, 18, 8.5);
    }

    @Test
    void shapeFollowsTheLineOrTheSheet() {
        List<double[]> l = lines(build(line(0, 0, 0, 20), linetype(shape(4, 1.0, 0.0, 0.0, 0.0)), style("a.shx")));
        assertLine(l, 0, 7, -4, 7);
        l = lines(build(line(0, 0, 0, 20), linetype(shape(4 | DwgLtype.SHAPE_ABSOLUTE, 1.0, 0.0, 0.0, 0.0)), style("a.shx")));
        assertLine(l, 0, 7, 0, 11);
    }

    @Test
    void readableTextIsTurnedAroundItsMiddle() {
        // "A" as a line of 4 up of 10, 10 high: from right to left it would hang down from the line
        DwgLtype.Dash plain = new DwgLtype.Dash(-4, 0, 0, 0, 10, 0, 2, "A", DwgHandleRef.of(STYLE));
        DwgLtype.Dash readable = new DwgLtype.Dash(-4, 0, 0, 0, 10, 0, 2 | DwgLtype.SHAPE_READABLE, "A", DwgHandleRef.of(STYLE));
        assertLine(lines(build(line(20, 0, 0, 0), linetype(plain), style("a.shx"))), 13, 0, 13, -4);
        assertLine(lines(build(line(20, 0, 0, 0), linetype(readable), style("a.shx"))), 13, -10, 13, -6);
        assertLine(lines(build(line(0, 0, 20, 0), linetype(readable), style("a.shx"))), 7, 0, 7, 4);
    }

    @Test
    void withoutTheShapeFileOnlyTheDashesAreDrawn() {
        assertEquals(3, lines(build(line(0, 0, 20, 0), linetype(shape(4, 2.0, 0.0, 0.0, 0.0)), style("none.shx"))).size());
        DwgShape s = shapeEntity();
        Renderer r = renderer();
        r.renderSvg(build(s, style("none.shx")));       // nothing to draw, and no exception
    }

    @Test
    void shapeEntityIsScaledSlantedAndTurned() {
        DwgShape s = shapeEntity();
        assertLine(lines(build(s, style("a.shx"))), 5, 5, 5, 13);
        s.setAngle(Math.PI / 2);
        assertLine(lines(build(s, style("a.shx"))), 5, 5, -3, 5);
        s.setAngle(0);
        s.setExtrusion(new double[] {0, 0, -1});
        assertLine(lines(build(s, style("a.shx"))), -5, 5, -5, 13);
    }

    @Test
    void patternFitsACircleAWholeNumberOfTimes() {
        DwgCircle c = inModelSpace(new DwgCircle(), 0x21);
        c.setCenter(new Point3D(0, 0, 0));
        c.setRadius(33.0 / 2 / Math.PI);                // 3.3 patterns: 3 are drawn
        assertEquals(3, dashes(dashed(c)));
        c.setRadius(37.0 / 2 / Math.PI);
        assertEquals(4, dashes(dashed(c)));
    }

    /** The vertices a curve fit adds have later handles than those they stand between. */
    @Test
    void verticesAreInTheOrderOfThePolyline() {
        DwgPolyline2D p = inModelSpace(new DwgPolyline2D(), 0x50);
        for (long h : new long[] {0x51, 0x54, 0x52}) {
            p.addVertexHandle(DwgHandleRef.of(h));
        }
        List<double[]> l = lines(build(p, vertex(0x51, 0, 0), vertex(0x52, 20, 0), vertex(0x54, 10, 5)));
        assertEquals(2, l.size());
        assertLine(l, 0, 0, 10, 5);
        assertLine(l, 10, 5, 20, 0);
    }

    private static DwgVertex2D vertex(long handle, double x, double y) {
        DwgVertex2D v = new DwgVertex2D();
        v.setHandle(handle);
        v.setOwnerHandle(DwgHandleRef.of(0x50));
        v.setLocation(new Point3D(x, y, 0));
        v.setLayerHandle(DwgHandleRef.of(0x10));
        return v;
    }

    private static DwgShape shapeEntity() {
        DwgShape s = inModelSpace(new DwgShape(), 0x22);
        s.setInsertionPoint(new Point3D(5, 5, 0));
        s.setScale(2);
        s.setValue("WIDTH", 1.0);
        s.setValue("SHAPENO", 65);
        s.setValue("STYLE", DwgHandleRef.of(STYLE));
        return s;
    }

    private static DwgLtype.Dash shape(int flags, double scale, double x, double y, double rotation) {
        return new DwgLtype.Dash(-4, 65, x, y, scale, rotation, flags, null, DwgHandleRef.of(STYLE));
    }

    private static DwgLtype linetype(DwgLtype.Dash gap) {
        DwgLtype t = new DwgLtype();
        t.setHandle(0x31);
        t.setName("X");
        t.addDash(new DwgLtype.Dash(6, 0, 0, 0, 1, 0, 0, null, null));
        t.addDash(gap);
        return t;
    }

    private static DwgStyle style(String font) {
        DwgStyle s = new DwgStyle();
        s.setHandle(STYLE);
        s.setWidth(1);
        s.setFontFilename(font);
        return s;
    }

    private static DwgLine line(double x0, double y0, double x1, double y1) {
        DwgLine l = inModelSpace(new DwgLine(), 0x20);
        l.setStart(new Point3D(x0, y0, 0));
        l.setEnd(new Point3D(x1, y1, 0));
        return withLinetype(l);
    }

    private static <T extends AbstractDwgEntity> T withLinetype(T e) {
        e.setLineTypeFlags(3);
        e.setLineTypeHandle(DwgHandleRef.of(0x31));
        return e;
    }

    private Drawing dashed(AbstractDwgEntity e) {
        return build(withLinetype(e), linetype(new DwgLtype.Dash(-4, 0, 0, 0, 1, 0, 0, null, null)));
    }

    private static <T extends AbstractDwgEntity> T inModelSpace(T e, long handle) {
        e.setHandle(handle);
        e.setLayerHandle(DwgHandleRef.of(0x10));
        e.setEntityMode(2);
        return e;
    }

    private static Drawing build(DwgObject... objects) {
        DocumentDrawing.Builder b = new DocumentDrawing.Builder();
        DwgLine size = inModelSpace(new DwgLine(), 0x1F);       // makes the picture reach from -50 to 50
        size.setStart(new Point3D(-50, -50, 0));
        size.setEnd(new Point3D(50, 50, 0));
        b.accept(size);
        for (DwgObject o : objects) {
            b.accept(o);
        }
        Drawing d = b.build();
        assertEquals(0, d.failedCount);
        return d;
    }

    private Renderer renderer() {
        Renderer r = new Renderer();
        r.scale = 1;
        r.installedFonts = false;
        r.fontFolders.add(dir);
        return r;
    }

    /** The strokes of the drawing as segments, in drawing units. */
    private List<double[]> lines(Drawing d) {
        List<double[]> list = new ArrayList<>();
        Matcher path = Pattern.compile("<path d=\"([^\"]+)\"[^>]*stroke=\"#").matcher(renderer().renderSvg(d));
        while (path.find()) {
            Matcher m = Pattern.compile("([MLH])([-0-9.]+) ([-0-9.]+)").matcher(path.group(1));
            double[] at = null;
            while (m.find()) {
                double[] to = { Double.parseDouble(m.group(2)) - 70, 70 - Double.parseDouble(m.group(3)) };
                if (m.group(1).equals("L") && at[0] > -49) {
                    list.add(new double[] { at[0], at[1], to[0], to[1] });
                }
                at = to;
            }
        }
        return list;
    }

    /** How many dashes there are. */
    private int dashes(Drawing d) {
        int n = 0;
        double[] last = null;
        for (double[] l : lines(d)) {
            if (Math.hypot(l[2] - l[0], l[3] - l[1]) < 0.02) {
                continue;
            }
            n += last == null || Math.hypot(last[2] - l[0], last[3] - l[1]) > 0.05 ? 1 : 0;
            last = l;
        }
        return n;
    }

    private static void assertLine(List<double[]> lines, double... expected) {
        for (double[] l : lines) {
            boolean same = true;
            for (int i = 0; i < 4; i++) {
                same &= Math.abs(l[i] - expected[i]) < 0.02;
            }
            if (same) {
                return;
            }
        }
        StringBuilder all = new StringBuilder();
        lines.forEach(l -> all.append(java.util.Arrays.toString(l)));
        org.junit.jupiter.api.Assertions.fail(java.util.Arrays.toString(expected) + " is not in " + all);
    }
}
