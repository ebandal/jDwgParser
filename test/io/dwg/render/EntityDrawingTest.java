package io.dwg.render;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.junit.jupiter.api.Test;

import io.dwg.core.type.CmColor;
import io.dwg.core.type.DwgHandleRef;
import io.dwg.core.type.Point2D;
import io.dwg.core.type.Point3D;
import io.dwg.entities.AbstractDwgEntity;
import io.dwg.entities.DwgObject;
import io.dwg.entities.XDataRecord;
import io.dwg.entities.concrete.DwgAttdef;
import io.dwg.entities.concrete.DwgBlockHeader;
import io.dwg.entities.concrete.DwgDictionary;
import io.dwg.entities.concrete.DwgDictionaryVar;
import io.dwg.entities.concrete.DwgDimStyle;
import io.dwg.entities.concrete.DwgGenericObject;
import io.dwg.entities.concrete.DwgImage;
import io.dwg.entities.concrete.DwgLayer;
import io.dwg.entities.concrete.DwgLeader;
import io.dwg.entities.concrete.DwgLine;
import io.dwg.entities.concrete.DwgMLeader;
import io.dwg.entities.concrete.DwgMLine;
import io.dwg.entities.concrete.DwgMLineStyle;
import io.dwg.entities.concrete.DwgMText;
import io.dwg.entities.concrete.DwgPolylineMesh;
import io.dwg.entities.concrete.DwgRay;
import io.dwg.entities.concrete.DwgSortEntsTable;
import io.dwg.entities.concrete.DwgTable;
import io.dwg.entities.concrete.DwgText;
import io.dwg.entities.concrete.DwgTolerance;
import io.dwg.entities.concrete.DwgVertexMesh;
import io.dwg.entities.concrete.DwgWipeout;
import io.dwg.entities.concrete.DwgXLine;
import io.dwg.render.model.Drawing;
import io.dwg.render.model.entity.Compound;
import io.dwg.render.model.entity.Entity;
import io.dwg.render.model.entity.Insert;
import io.dwg.render.model.entity.Leader;
import io.dwg.render.model.entity.MLeader;
import io.dwg.render.model.entity.PolygonMesh;
import io.dwg.render.model.entity.Text;
import io.dwg.render.model.entity.Wireframe;

/** Drawing of draw orders, WIPEOUT, TOLERANCE, RAY, XLINE, IMAGE, MLINE, ATTDEF, polygon meshes, tables, arrow heads and MULTILEADER frames. */
class EntityDrawingTest {

    private static final long STYLE = 0x30;
    private static final Pattern SEGMENT =
            Pattern.compile("<path d=\"M([-0-9.]+) ([-0-9.]+)L([-0-9.]+) ([-0-9.]+)\"[^>]*stroke=");

    // --- RAY and XLINE ---

    @Test
    void infiniteLinesDoNotWidenThePicture() {
        DwgLine line = line(0, 0, 100, 50);
        assertArrayEquals(size(build(line)), size(build(line, xline(50, 25, 0, 1), ray(900, 900, 1, 1))));
    }

    @Test
    void xlineCrossesThePictureAndRayStartsAtItsPoint() {
        DwgLine line = line(0, 0, 100, 50);
        double[] base = segments(build(line)).get(0);
        double[] x = segments(build(line, xline(50, 25, 0, 1))).get(1);
        assertEquals(base[0] + 50, x[0], 0.02);
        assertEquals(base[0] + 50, x[2], 0.02);
        assertTrue(Math.abs(x[3] - x[1]) >= 50, "from edge to edge");
        double[] r = segments(build(line, ray(50, 25, 0, 1))).get(1);
        assertEquals(base[1] + 25, r[1], 0.02);
        assertTrue(r[3] >= base[1] + 50, "upwards only");
    }

    @Test
    void infiniteLineOutsideOfThePictureIsNotDrawn() {
        assertEquals(1, segments(build(line(0, 0, 100, 50), xline(900, 0, 0, 1), ray(50, 900, 0, 1))).size());
    }

    @Test
    void drawingOfOnlyAnXlineIsNotEmpty() {
        assertEquals(1, segments(build(xline(5, 5, 1, 0))).size());
        assertEquals(null, new Renderer().imageSizeOf(build(xline(5, 5, 0, 0))));
    }

    // --- IMAGE (spec 20.4.80) ---

    @Test
    void imageFrameIsTheWholeImageOrItsClipBoundary() {
        DwgImage i = inModelSpace(new DwgImage(), 0x48);
        i.setInsertionPoint(Point3D.of(100, 200, 0));
        i.setUVector(new double[] {2, 0, 0});
        i.setVVector(new double[] {0, 3, 0});
        i.setWidth(10);
        i.setHeight(5);
        assertWire(build(i), new double[][] {{100, 215}, {120, 215}, {120, 200}, {100, 200}, {100, 215}});
        // a polygon in pixels, y down
        i.setClippingState(1);
        i.setValue("CLIPBOUNDARY", new ArrayList<Object>(Arrays.asList(
                Point3D.of(-0.5, -0.5, 0), Point3D.of(4.5, -0.5, 0), Point3D.of(-0.5, 1.5, 0))));
        assertWire(build(i), new double[][] {{100, 215}, {110, 215}, {100, 209}, {100, 215}});
        i.setClippingState(0);
        assertEquals(5, ((Wireframe) ((Compound) build(i).modelSpace.get(0)).parts.get(0)).wires.get(0).length);
    }

    @Test
    void imageShowsThePathOfItsFile() {
        DwgImage i = inModelSpace(new DwgImage(), 0x48);
        i.setInsertionPoint(Point3D.of(100, 200, 0));
        i.setUVector(new double[] {0, 2, 0});                               // turned by 90 degrees
        i.setVVector(new double[] {-3, 0, 0});
        i.setWidth(10);
        i.setHeight(6);
        i.setValue("IMAGEDEF", DwgHandleRef.of(0x90));
        assertEquals(1, ((Compound) build(i).modelSpace.get(0)).parts.size(), "without the definition");
        DwgGenericObject c = new DwgGenericObject(io.dwg.entities.DwgObjectType.UNKNOWN);
        c.setHandle(0x90);
        c.setClassName("IMAGEDEF");
        c.setValue("FILEPATH", "/a/b.png");
        i.setClippingState(1);
        i.setValue("CLIPBOUNDARY", new ArrayList<Object>(Arrays.asList(Point3D.of(0, 0, 0), Point3D.of(2, 2, 0))));
        Text t = (Text) ((Compound) build(i, c).modelSpace.get(0)).parts.get(1);
        assertEquals("\\a\\b.png", t.text);
        assertEquals(20 / 8.0, t.height, 1e-9);
        assertEquals(Math.PI / 2, t.rotation, 1e-9);
        assertArrayEquals(new double[] {91, 210}, t.alignment, 1e-9);
        assertEquals(0.5, t.lowered, 0);
        i.setVVector(new double[] {3, 0, 0});
        t = (Text) ((Compound) build(i, c).modelSpace.get(0)).parts.get(1);
        assertEquals(-0.5, t.lowered, 0, "V to the other side");
        c.setValue("FILEPATH", "");
        assertEquals(1, ((Compound) build(i, c).modelSpace.get(0)).parts.size());
    }

    // --- MLINE (spec 20.4.50, 20.4.73) ---

    @Test
    void mlineElementsFollowTheMiterAndStopAtCuts() {
        DwgMLine m = mline(new double[] {0.5, 0}, new double[] {-0.5, 0, 4, 6});
        Compound c = (Compound) build(m, mlineStyle(0)).modelSpace.get(0);
        assertEquals(2, c.parts.size());
        Wireframe first = (Wireframe) c.parts.get(0);
        assertEquals(1, first.color);
        assertEquals(1, first.wires.size());
        assertArrayEquals(new double[] {0, 0.5, 0}, first.wires.get(0)[0], 1e-9);
        assertArrayEquals(new double[] {10, 0.5, 0}, first.wires.get(0)[1], 1e-9);
        Wireframe second = (Wireframe) c.parts.get(1);
        assertEquals(Entity.COLOR_BYBLOCK, second.color);
        assertEquals(2, second.wires.size());
        assertEquals(4, second.wires.get(0)[1][0], 1e-9);
        assertEquals(6, second.wires.get(1)[0][0], 1e-9);
        assertEquals(10, second.wires.get(1)[1][0], 1e-9);
    }

    @Test
    void mlineCapsFollowTheStyleFlags() {
        DwgMLine m = mline(new double[] {0.5, 0}, new double[] {-0.5, 0});
        assertEquals(2, ((Compound) build(m, mlineStyle(1)).modelSpace.get(0)).parts.size());
        Compound c = (Compound) build(m, mlineStyle(16 + 256)).modelSpace.get(0);
        assertEquals(3, c.parts.size());
        assertEquals(2, ((Wireframe) c.parts.get(2)).wires.size());
        assertEquals(3, count(svg(build(m, mlineStyle(16 + 256))), "<path"));
    }

    // --- arrow heads ---

    @Test
    void arrowSizeComesFromTheDimensionStyleOrItsOverrides() {
        DwgLeader s = leader();
        assertEquals(6, arrow(s).arrowSize, 1e-9);
        s.addXData(new XDataRecord(1000, "DSTYLE"));
        s.addXData(new XDataRecord(1002, "{"));
        s.addXData(new XDataRecord(1070, 41));
        s.addXData(new XDataRecord(1040, 5.0));
        s.addXData(new XDataRecord(1002, "}"));
        assertEquals(10, arrow(s).arrowSize, 1e-9);
        s.setArrowheadOn(false);
        assertEquals(0, arrow(s).arrowSize, 0);
    }

    @Test
    void arrowHeadIsFilledAtTheFirstPoint() {
        DwgLeader s = leader();
        String with = svg(build(s, dimStyle()));
        s.setArrowheadOn(false);
        String without = svg(build(s, dimStyle()));
        assertEquals(count(without, "<path") + 1, count(with, "<path"));
    }

    // --- MULTILEADER ---

    @Test
    void textFrameIsDrawnRoundTheTextOnlyWhenOn() {
        DwgMLeader s = textLeader();
        MLeader off = (MLeader) build(s).modelSpace.get(0);
        assertTrue(off.frameGap < 0);
        String without = svg(build(s));
        s.setValue("TEXTFRAME", true);
        MLeader on = (MLeader) build(s).modelSpace.get(0);
        assertEquals(2, on.frameGap, 0);
        assertEquals(count(without, "<path") + 1, count(svg(build(s)), "<path"));
    }

    @Test
    void multileaderArrowsUseTheContextSizeAndLineOverrides() {
        DwgMLeader s = textLeader();
        assertEquals(3, ((MLeader) build(s).modelSpace.get(0)).lines.get(0).arrowSize, 0);
        assertEquals(0, ((MLeader) build(s).modelSpace.get(0)).lines.get(1).arrowSize, 0, "none on the landing");
        Map<?, ?> root = (Map<?, ?>) ((List<?>) s.context().get("ROOTS")).get(0);
        @SuppressWarnings("unchecked")
        Map<String, Object> line = (Map<String, Object>) ((List<?>) root.get("LINES")).get(0);
        line.put("ARROWHEAD", DwgHandleRef.of(0x77));
        line.put("OVERRIDES", 0);
        assertEquals(0, ((MLeader) build(s).modelSpace.get(0)).lines.get(0).arrowBlock);
        line.put("OVERRIDES", 32);
        assertEquals(0x77, ((MLeader) build(s).modelSpace.get(0)).lines.get(0).arrowBlock);
    }

    @Test
    void leaderWithoutDoglegAndSplineGoToTheEndOfTheLanding() {
        DwgMLeader s = textLeader();
        Map<?, ?> root = (Map<?, ?>) ((List<?>) s.context().get("ROOTS")).get(0);
        io.dwg.core.type.Point3D c = (io.dwg.core.type.Point3D) root.get("CONNECTION");
        io.dwg.core.type.Point3D d = (io.dwg.core.type.Point3D) root.get("DIRECTION");
        double length = ((Number) root.get("LANDINGDISTANCE")).doubleValue();
        double[] bend = { c.x(), c.y() }, end = { c.x() + d.x() * length, c.y() + d.y() * length };
        assertEquals(2, leaderLines(s).size(), "the line and the landing");
        assertEnd(bend, leaderLines(s).get(0));
        assertEnd(end, leaderLines(s).get(1));
        s.setValue("DOGLEG", false);
        assertEquals(1, leaderLines(s).size());
        assertEnd(end, leaderLines(s).get(0));
        s.setValue("LEADERTYPE", 2);
        for (boolean dogleg : new boolean[] { false, true }) {
            s.setValue("DOGLEG", dogleg);
            assertEquals(1, leaderLines(s).size());
            assertEnd(end, leaderLines(s).get(0));
            assertEquals(d.x(), leaderLines(s).get(0).endTangent[0], 0);
        }
    }

    private static List<Leader> leaderLines(DwgMLeader s) {
        return ((MLeader) build(s).modelSpace.get(0)).lines;
    }

    private static void assertEnd(double[] expected, Leader l) {
        assertArrayEquals(expected, Arrays.copyOf(l.points[l.points.length - 1], 2), 1e-9);
    }

    @Test
    void attributeDefinitionHasItsStyle() {
        DwgAttdef a = attdef(0, 0);
        a.setStyleHandle(DwgHandleRef.of(0x11));
        assertEquals(0x11, ((Text) build(a).modelSpace.get(0)).styleHandle);
    }

    @Test
    void blockLabelsTakeThePlaceOfTheirAttributeDefinition() {
        DwgMLeader s = textLeader();
        s.context().put("HASTEXT", false);
        s.context().put("HASBLOCK", true);
        s.context().put("BLOCK", DwgHandleRef.of(0x20));
        Map<String, Object> label = new LinkedHashMap<>();
        label.put("ATTDEF", DwgHandleRef.of(0x50));
        label.put("TEXT", "17");
        s.setValue("BLOCKLABELS", new ArrayList<Object>(Collections.singletonList(label)));
        // the definition comes after the MULTILEADER, as it may in a file
        MLeader m = (MLeader) build(s, attdef(0, 0x20)).modelSpace.get(0);
        assertEquals(1, m.blockTexts.size());
        assertEquals("17", m.blockTexts.get(0).text);
        assertArrayEquals(new double[] {3, 4}, m.blockTexts.get(0).insertion, 0);
        assertTrue(((MLeader) build(s, attdef(1, 0x20)).modelSpace.get(0)).blockTexts.isEmpty(), "invisible");
    }

    // --- ATTDEF, polygon mesh, table ---

    @Test
    void attributeDefinitionShowsItsTagOutsideOfBlocks() {
        assertEquals("TAG", ((Text) build(attdef(0, 0)).modelSpace.get(0)).text);
        assertTrue(blockTexts(attdef(0, 0x20)).isEmpty());
        assertTrue(blockTexts(attdef(3, 0x20)).isEmpty(), "constant but invisible");
        List<Entity> constant = blockTexts(attdef(2, 0x20));
        assertEquals(1, constant.size());
        assertEquals("value", ((Text) constant.get(0)).text);
    }

    @Test
    void polygonMeshIsAGridAndAFittedOneSkipsItsControlPoints() {
        DwgPolylineMesh p = new DwgPolylineMesh();
        p.setMVertexCount(2);
        p.setNVertexCount(3);
        DwgObject[] o = new DwgObject[7];
        o[0] = inModelSpace(p, 0x40);
        for (int i = 0; i < 6; i++) {
            o[i + 1] = meshVertex(i % 3 * 10, i / 3 * 10, 64);
        }
        Drawing d = build(o);
        assertEquals(1, d.modelSpace.size());
        assertEquals(6, ((PolygonMesh) d.modelSpace.get(0)).vertices.size());
        assertEquals(1, count(svg(d), "<path"));
        assertEquals(7, count(svg(d), "M") - count(svg(build(line(0, 0, 20, 10))), "M") + 1);

        p.setCurveType(5);
        p.setMDensity(1);
        p.setNDensity(2);
        o[1] = meshVertex(0, 0, 64 + 8);
        o[2] = meshVertex(5, 0, 64 + 8);
        PolygonMesh fitted = (PolygonMesh) build(o).modelSpace.get(0);
        assertEquals(1, fitted.m);
        assertEquals(2, fitted.vertices.size());
    }

    @Test
    void tableIsAnInsertOfItsBlock() {
        DwgTable t = new DwgTable();
        t.setInsertionPoint(Point3D.of(1, 2, 0));
        t.setBlockHeaderHandle(DwgHandleRef.of(0x20));
        Insert i = (Insert) build(inModelSpace(t, 0x41)).modelSpace.get(0);
        assertTrue(i.table);
        assertEquals(0x20, i.blockHandle);
    }

    // --- colors, linetypes, widths, gradients ---

    @Test
    void trueColorsAreDrawnAsTheirRgbValue() {
        DwgLine l = line(0, 0, 100, 50);
        l.setColor(new CmColor(0, 0x123456, (byte) 0xC2));
        assertTrue(svg(build(l)).contains("#123456"));
    }

    /** Dash 6, gap 4 on a line of 30: the pattern is centered, with a dash of 3 at both ends. */
    @Test
    void linetypeStartsAndEndsWithTheSameDash() {
        DwgLine l = line(0, 0, 30, 0);
        l.setLineTypeFlags(3);
        l.setLineTypeHandle(DwgHandleRef.of(0x31));
        assertDashes(new double[] {0, 3, 7, 13, 17, 23, 27, 30}, svg(build(l, linetype())));
        l.setLineTypeScale(100);
        assertEquals(1, segments(build(l, linetype())).size(), "too short for the pattern: continuous");
        l.setLineTypeScale(0.01);
        assertEquals(1, segments(build(l, linetype())).size(), "too dense: continuous");
    }

    @Test
    void linetypeComesFromTheLayerAndLtscaleCounts() {
        DwgLine l = line(0, 0, 30, 0);
        l.setLineTypeFlags(0);
        io.dwg.entities.concrete.DwgLayer layer = new io.dwg.entities.concrete.DwgLayer();
        layer.setHandle(0x10);
        layer.setName("dashed");
        layer.setOn(true);
        layer.setColor(new CmColor(7));
        layer.setLineTypeHandle(DwgHandleRef.of(0x31));
        assertDashes(new double[] {0, 3, 7, 13, 17, 23, 27, 30}, svg(build(l, linetype(), layer)));
        Drawing d = build(l, linetype(), layer);
        d.linetypeScale = 2;
        assertDashes(new double[] {0, 11, 19, 30}, svg(d));
        l.setLineTypeFlags(2);
        assertEquals(1, segments(build(l, linetype(), layer)).size());
    }

    @Test
    void polylineWidthsWidenThePictureAndAreFilled() {
        io.dwg.entities.concrete.DwgLwPolyline p = inModelSpace(new io.dwg.entities.concrete.DwgLwPolyline(), 0x49);
        p.vertices().add(new Point2D(0, 0));
        p.vertices().add(new Point2D(100, 0));
        int[] thin = size(build(p));
        assertEquals(1, count(svg(build(p)), "stroke=\"#"));
        p.setConstantWidth(10);
        String wide = svg(build(p));
        assertEquals(1, count(wide, "stroke=\"none\""));
        double ratio = (double) size(build(p))[1] / thin[1];
        assertTrue(ratio > 1.5, "taller by the width: " + ratio);
        p.widths().add(new double[] {10, 0});
        p.widths().add(new double[] {0, 0});
        assertEquals(1, count(svg(build(p)), "stroke=\"none\""), "a line getting thinner");
    }

    @Test
    void gradientGoesFromTheFirstColorToTheLast() {
        io.dwg.render.model.entity.Hatch h = new io.dwg.render.model.entity.Hatch();
        h.extrusion = new double[] {0, 0, 1};
        h.solidFill = true;
        h.color = 7;
        io.dwg.render.model.entity.Hatch.Loop loop = new io.dwg.render.model.entity.Hatch.Loop();
        loop.polyline = true;
        loop.closed = true;
        loop.vertices = new double[][] {{0, 0, 0}, {100, 0, 0}, {100, 50, 0}, {0, 50, 0}};
        h.loops.add(loop);
        h.gradient = new int[] {5, 2};
        h.gradientName = "LINEAR";
        Drawing d = new Drawing();
        d.modelSpace.add(h);
        java.awt.image.BufferedImage image = new Renderer().render(d);
        int y = image.getHeight() / 2, w = image.getWidth();
        java.awt.Color left = new java.awt.Color(image.getRGB(w / 20, y));
        java.awt.Color right = new java.awt.Color(image.getRGB(w - w / 20, y));
        assertTrue(left.getBlue() > 200 && left.getRed() < 50, left.toString());
        assertTrue(right.getBlue() < 50 && right.getRed() > 200, right.toString());
        h.gradientName = "INVLINEAR";
        assertTrue(new java.awt.Color(new Renderer().render(d).getRGB(w / 20, y)).getRed() > 200);
    }

    @Test
    void filledMlineHasAFillBetweenItsOuterLines() {
        DwgMLineStyle s = mlineStyle(2);
        s.setFillColor(new CmColor(3));
        Compound c = (Compound) build(mline(new double[] {0.5, 0}, new double[] {-0.5, 0}), s).modelSpace.get(0);
        assertEquals(3, c.parts.size());
        assertEquals(3, c.parts.get(0).color, "behind the lines");
        assertArrayEquals(new double[] {0, -0.5, 0},
                ((io.dwg.render.model.entity.Solid) c.parts.get(0)).corners[0], 1e-9);
    }

    @Test
    void splineThroughTwoPointsBendsByItsTangents() {
        double[][] fit = {{0, 0}, {3, 4}};
        List<double[]> p = Curves.through(fit, new double[] {0, 5, 0}, new double[] {0, 5, 0}, 0);
        // Hermite: a quarter along, 10/64 of the chord and 9/64 - 3/64 of the tangents times 5
        double[] q = p.get((p.size() - 1) / 4);
        assertArrayEquals(new double[] {3 * 10 / 64.0, 4 * 10 / 64.0 + 5 * 5 * 6 / 64.0}, q, 1e-9);
        q = Curves.through(fit, new double[] {0, 5, 0}, new double[] {0, 5, 0}, Curves.KNOTS_UNIFORM).get((p.size() - 1) / 4);
        assertArrayEquals(new double[] {3 * 10 / 64.0, 4 * 10 / 64.0 + 5 * 6 / 64.0}, q, 1e-9);
        q = Curves.through(fit, new double[3], null, 0).get((p.size() - 1) / 2);
        assertArrayEquals(new double[] {1.5, 2}, q, 1e-9, "straight without tangents");
    }

    @Test
    void splineWithoutTangentsEndsWithoutCurvature() {
        List<double[]> p = Curves.through(new double[][] {{0, 0}, {10, 0}, {10, 10}}, new double[3], new double[3], 0);
        // by symmetry the slope in the middle is (1/2, 1/2) and at the start (5/4, -1/4)
        double[] q = p.get((p.size() - 1) / 4);
        assertArrayEquals(new double[] {5 + 10 * (1.25 - 0.5) / 8, 10 * (-0.25 - 0.5) / 8}, q, 1e-9);
    }

    @Test
    void linesAtTextAreSwitchedByItsCodes() {
        TextFont font = TextFont.SYSTEM;
        java.awt.geom.Path2D.Double[] p = TextShapes.aligned(font, "A%%uBC%%uD", 10, 1, 0, 0, 0);
        java.awt.geom.Rectangle2D r = p[1].getBounds2D();
        assertEquals(10 * font.width("A"), r.getMinX(), 1e-6);
        assertEquals(10 * font.width("ABC"), r.getMaxX(), 1e-6);
        assertEquals(-3, r.getMinY(), 1e-6);
        r = TextShapes.aligned(font, "%%O%%kAB  ", 10, 1, 0, 2, 0)[1].getBounds2D();
        assertEquals(-10 * font.width("AB  "), r.getMinX(), 1e-6, "to the end, with the spaces");
        assertEquals(0, r.getMaxX(), 1e-6);
        assertEquals(5, r.getMinY(), 1e-6);
        assertEquals(12.5, r.getMaxY(), 1e-6);
        assertNull(TextShapes.aligned(font, "50%%%%%d", 10, 1, 0, 0, 0)[1].getCurrentPoint());
    }

    @Test
    void splineLeaderGoesSmoothlyIntoItsLanding() {
        List<double[]> p = Curves.leader(new double[][] {{0, 0}, {10, 20}}, new double[] {1, 0, 0});
        double[] a = p.get(p.size() - 2), b = p.get(p.size() - 1);
        assertArrayEquals(new double[] {10, 20}, b, 1e-9);
        assertTrue(Math.abs(b[1] - a[1]) < 0.3 * Math.abs(b[0] - a[0]), "horizontal at its end");
    }

    @Test
    void splineLeaderIsSmoothAtItsPointsAndStraightAtItsEnds() {
        double[][] fit = {{0, 0}, {3, 4}, {13, 4}, {20, 30}};
        List<double[]> p = Curves.leader(fit, null);
        int span = (p.size() - 1) / 3;
        for (int i = 0; i < fit.length; i++) {
            assertArrayEquals(fit[i], p.get(i * span), 1e-9);
        }
        assertEquals(Math.atan2(4, 3), angle(p, 0), 0.1);
        assertEquals(Math.atan2(26, 7), angle(p, p.size() - 2), 0.1);
        for (int i = 1; i < 3; i++) {
            assertEquals(angle(p, i * span - 1), angle(p, i * span), 0.25, "no corner at point " + i);
        }
    }

    private static double angle(List<double[]> p, int i) {
        return Math.atan2(p.get(i + 1)[1] - p.get(i)[1], p.get(i + 1)[0] - p.get(i)[0]);
    }

    // --- hook line of a LEADER (spec 20.4.47) ---

    @Test
    void steepLeaderToATextGetsAHookLine() {
        DwgLeader s = hooked(50, 50, 0);
        double[][] p = arrow(s).points;             // DIMASZ 3 x DIMSCALE 2
        assertEquals(3, p.length);
        assertArrayEquals(new double[] {44, 50}, Arrays.copyOf(p[1], 2), 1e-9);
        assertArrayEquals(new double[] {50, 50}, Arrays.copyOf(p[2], 2), 1e-9);
        assertEquals(2, arrow(hooked(50, 5, 0)).points.length, "less than 15 degrees");
        assertEquals(2, arrow(hooked(50, 50, 3)).points.length, "no annotation");
        s.setValue("HOOKLINEONXDIR", true);
        assertEquals(56, arrow(s).points[1][0], 1e-9);
        s.setPathType(1);
        assertEquals(2, arrow(s).points.length, "a spline");
    }

    @Test
    void leaderGoesOnUnderATextAboveIt() {
        DwgMText t = inModelSpace(new DwgMText(), 0x61);
        t.setLocation(Point3D.of(52, 55, 0));
        t.setHeight(5);
        t.setExtentsWidth(20);
        t.setText("abc");
        DwgLeader s = hooked(50, 50, 0);
        s.setValue("ASSOCIATED", DwgHandleRef.of(0x61));
        DwgDimStyle style = dimStyle();
        assertEquals(3, ((Leader) build(s, t, style).modelSpace.get(0)).points.length);
        style.set("DIMTAD", 1);
        double[][] p = ((Leader) build(s, t, style).modelSpace.get(0)).points;
        assertEquals(4, p.length);
        assertArrayEquals(new double[] {50 + 0.625 * 2 + 20, 50}, Arrays.copyOf(p[3], 2), 1e-9);
    }

    /** From (0, 0) to a point, with an annotation of a type of §20.4.47. */
    private static DwgLeader hooked(double x, double y, int annotation) {
        DwgLeader s = inModelSpace(new DwgLeader(), 0x46);
        s.addPoint(Point3D.of(0, 0, 0));
        s.addPoint(Point3D.of(x, y, 0));
        s.setValue("DIMSTYLE", DwgHandleRef.of(STYLE));
        s.setValue("ANNOTTYPE", annotation);
        s.setValue("XDIRECTION", Point3D.of(1, 0, 0));
        s.setValue("HOOKLINEONXDIR", false);
        return s;
    }

    @Test
    void colorBookColorIsThatOfItsDbcolor() {
        DwgLine l = line(0, 0, 100, 50);
        l.setColor(new CmColor(85));
        l.setColorHandle(DwgHandleRef.of(0x90));
        assertEquals(85, build(l).modelSpace.get(0).color, "without the object: the nearest index");
        DwgGenericObject c = new DwgGenericObject(io.dwg.entities.DwgObjectType.UNKNOWN);
        c.setHandle(0x90);
        c.setClassName("DBCOLOR");
        c.setValue("COLOR", new CmColor(0, 0x61993B, (byte) 0xC2));
        assertEquals(1, count(svg(build(l, c)), "stroke=\"#61993b\""));
    }

    // --- lineweights ---

    @Test
    void lineIsAsWideAsItsLineweight() {
        DwgLine l = line(0, 0, 100, 50);
        l.setLineWeight(17);                                                // 1.00 mm
        DwgLayer layer = layer(0x10, "A", 20);                              // 1.40 mm
        assertEquals(1, count(weighted(build(l, layer)), "stroke-width=\"10\""));
        l.setLineWeight(Entity.LINEWEIGHT_BYLAYER);
        assertEquals(1, count(weighted(build(l, layer)), "stroke-width=\"14\""));
        layer.setLineWeight(Entity.LINEWEIGHT_DEFAULT);
        assertEquals(1, count(weighted(build(l, layer)), "stroke-width=\"2.5\""));
        l.setLineWeight(0);
        assertEquals(1, count(weighted(build(l, layer)), "stroke-width"), "only the one of the group");
    }

    @Test
    void lineweightsAreDrawnWhenTheDrawingShowsThem() {
        DwgLine l = line(0, 0, 100, 50);
        l.setLineWeight(23);
        Drawing d = build(l);
        assertEquals(1, count(svg(d), "stroke-width"));
        d.lineweightsShown = true;                                          // 2.11 mm at 96 dpi
        assertEquals(1, count(svg(d), "stroke-width=\"7.975\""));
        d.paperWidth = 14;                                                  // 140 x 90 pixels with the margins
        d.paperHeight = 9;
        assertEquals(1, count(svg(d), "stroke-width=\"21.1\""));
        Renderer r = new Renderer();
        r.lineweights = false;
        assertEquals(1, count(r.renderSvg(d), "stroke-width"));
    }

    @Test
    void lineweightByBlockIsThatOfTheReference() {
        Drawing d = new Drawing();
        io.dwg.render.model.BlockHeader block = new io.dwg.render.model.BlockHeader();
        block.basePoint = new double[3];
        d.blocks.put(0x50L, block);
        io.dwg.render.model.entity.Line in = new io.dwg.render.model.entity.Line();
        in.start = new double[3];
        in.end = new double[] {100, 50, 0};
        d.blockEntities.put(0x50L, Arrays.asList(in));
        io.dwg.render.model.entity.Insert insert = new io.dwg.render.model.entity.Insert();
        insert.insertion = new double[3];
        insert.scale = new double[] {2, 2, 2};
        insert.blockHandle = 0x50;
        insert.lineweight = 13;                                             // 0.60 mm, not scaled with the block
        d.modelSpace.add(insert);
        assertEquals(1, count(weighted(d), "stroke-width=\"6\""));
        insert.lineweight = Entity.LINEWEIGHT_BYBLOCK;
        assertEquals(1, count(weighted(d), "stroke-width=\"2.5\""), "the default at the top");
    }

    @Test
    void pdfLinesHaveTheirLineweight() throws Exception {
        DwgLine l = line(0, 0, 100, 50);
        l.setLineWeight(17);
        Drawing d = build(l);
        Renderer r = weighted();
        byte[] wide = r.renderPdf(d);
        r.lineweights = false;
        assertTrue(!Arrays.equals(wide, r.renderPdf(d)));
        java.awt.image.BufferedImage image = weighted().render(d);
        assertEquals(0xFFFFFF, image.getRGB(20 + 50, image.getHeight() - 20 - 25 - 4) & 0xFFFFFF, "4 pixels off the line");
    }

    private static Renderer weighted() {
        Renderer r = new Renderer();
        r.scale = 1;
        r.lineweights = true;
        r.pixelsPerMm = 10;
        return r;
    }

    private static String weighted(Drawing d) {
        return weighted().renderSvg(d);
    }

    private static DwgLayer layer(long handle, String name, int weight) {
        DwgLayer l = new DwgLayer();
        l.setHandle(handle);
        l.setName(name);
        l.setOn(true);
        l.setLineWeight(weight);
        return l;
    }

    // --- color indexes ---

    @Test
    void colorIndexesHaveTheirShades() {
        int[][] colors = {{9, 0xDCDCDC}, {11, 0xFF7F7F}, {12, 0xDD0000}, {20, 0xFF3F00}, {37, 0x95704A}, {118, 0x007239},
            {249, 0x723947}, {250, 0x545454}, {255, 0xFAFAFA}};
        for (int[] c : colors) {
            DwgLine l = line(0, 0, 100, 50);
            l.setColor(new CmColor(c[0]));
            assertEquals(1, count(svg(build(l)), String.format("stroke=\"#%06x\"", c[1])), "color " + c[0]);
        }
    }

    // --- draw order (spec 20.4.93), WIPEOUT and text backgrounds ---

    @Test
    void entitiesAreDrawnInTheOrderOfTheirSortHandles() {
        DwgLine first = line(0, 0, 100, 0), second = line(0, 0, 100, 50);
        first.setHandle(0x40);
        second.setHandle(0x41);
        assertArrayEquals(new long[] {0x40, 0x41}, handles(build(first, second)));
        DwgSortEntsTable t = new DwgSortEntsTable();
        t.setBlock(0x1F);
        t.setEntities(new long[] {0x40});
        t.setSortHandles(new long[] {0x45});
        DwgBlockHeader model = new DwgBlockHeader();
        model.setHandle(0x1F);
        model.setBlockName("*Model_Space");
        model.setBasePoint(Point3D.of(0, 0, 0));
        Drawing d = build(model, first, second, t);
        assertArrayEquals(new long[] {0x41, 0x40}, handles(d));
        assertEquals(50, Math.abs(segments(d).get(0)[3] - segments(d).get(0)[1]), 0.02);
        t.setBlock(0x77);                                       // the table of another block
        assertArrayEquals(new long[] {0x40, 0x41}, handles(build(model, first, second, t)));
    }

    @Test
    void wipeoutHidesWhatIsDrawnBeforeItAndNotWhatComesAfter() {
        DwgLine before = line(0, 5, 100, 5), after = line(0, 15, 100, 15);
        after.setHandle(0x70);
        Drawing d = build(before, wipeout(0x60), after);
        java.awt.image.BufferedImage image = image(d);
        int x = 20 + 50, bottom = image.getHeight() - 20;
        assertEquals(0, image.getRGB(x, bottom - 5) & 0xFFFFFF);
        assertTrue((image.getRGB(x, bottom - 15) & 0xFF) > 60, "after the wipeout");
        assertTrue((image.getRGB(20 + 10, bottom - 5) & 0xFF) > 60, "beside it");
        DwgWipeout off = wipeout(0x60);
        off.setValue("DISPLAYPROPS", 6);                        // the image is not shown
        assertTrue((image(build(before, off, after)).getRGB(x, bottom - 5) & 0xFF) > 60);
    }

    @Test
    void wipeoutFrameFollowsTheVariable() {
        assertEquals(1, count(svg(build(wipeout(0x60))), "fill=\"none\""));
        DwgDictionary names = new DwgDictionary();
        names.setHandle(0x20);
        names.addEntry("WIPEOUTFRAME", DwgHandleRef.of(0x21));
        DwgDictionaryVar v = new DwgDictionaryVar();
        v.setHandle(0x21);
        v.setVarValue("0");
        assertEquals(0, count(svg(build(names, v, wipeout(0x60))), "fill=\"none\""));
        v.setVarValue("1");
        assertEquals(1, count(svg(build(names, v, wipeout(0x60))), "fill=\"none\""));
    }

    @Test
    void textBackgroundIsDrawnBehindItsText() {
        DwgMText t = inModelSpace(new DwgMText(), 0x61);
        t.setLocation(Point3D.of(0, 0, 0));
        t.setHeight(10);
        t.setText("abc");
        assertEquals(1, count(svg(build(t)), "stroke=\"none\""));
        t.setBackgroundFlags(1);
        t.setBackgroundScale(1.5);
        t.setBackgroundColor(new CmColor(1));
        String svg = svg(build(t));
        assertEquals(2, count(svg, "stroke=\"none\""));
        assertTrue(svg.indexOf("fill=\"#ff0000\"") < svg.lastIndexOf("stroke=\"none\""));
        int[] with = size(build(t));
        t.setBackgroundFlags(0);
        assertArrayEquals(size(build(t)), with, "it does not widen the picture");
    }

    // --- TOLERANCE (spec 20.4.49) ---

    @Test
    void toleranceHasABoxForEachFieldWithContent() {
        Compound c = (Compound) build(dimStyle(), tolerance("{\\Fgdt;j}%%v{\\Fgdt;n}%%v%%v%%v%%v\n{\\Fgdt;d}%%v%%v\n5"))
                .modelSpace.get(0);
        Wireframe boxes = part(c, 0);
        assertEquals(4, boxes.wires.size());
        // text height 2.5 x DIMSCALE 2 : each row is 10 high, the first round the insertion point
        assertBox(boxes, 0, 100, 45, 100 + 7.5 + 5, 55);
        assertBox(boxes, 1, 112.5, 45, 112.5 + 5 + 5, 55);
        assertBox(boxes, 2, 100, 35, 100 + 10 + 5, 45);
        assertEquals(100, boxes.wires.get(3)[0][0], 1e-9);
        assertEquals(25, boxes.wires.get(3)[0][1], 1e-9);
        assertEquals(1, c.parts.stream().filter(p -> p instanceof Text).count());
        // position 3 wires, diameter 2, profile of a surface 2
        assertEquals(7, part(c, 1).wires.size());
    }

    @Test
    void toleranceIsTurnedWithItsDirection() {
        DwgTolerance t = tolerance("{\\Fgdt;u}");
        t.setDirection(new double[] {0, 1, 0});
        assertBox(part((Compound) build(dimStyle(), t).modelSpace.get(0), 0), 0, 95, 50, 105, 65);
    }

    @Test
    void everyToleranceSymbolIsDrawn() {
        for (char c = 'a'; c <= 'u'; c++) {
            if (c != 'q') {
                Compound f = (Compound) build(dimStyle(), tolerance("{\\Fgdt;" + c + "}")).modelSpace.get(0);
                assertEquals(2, f.parts.size(), "symbol " + c);
            }
        }
    }

    // --- building ---

    private static DwgTolerance tolerance(String text) {
        DwgTolerance t = inModelSpace(new DwgTolerance(), 0x62);
        t.setInsertionPoint(Point3D.of(100, 50, 0));
        t.setDirection(new double[] {1, 0, 0});
        t.setToleranceText(text);
        t.setValue("DIMSTYLE", DwgHandleRef.of(STYLE));
        return t;
    }

    /** The {@code n}th wireframe of the parts: the boxes, then the symbols. */
    private static Wireframe part(Compound c, int n) {
        return (Wireframe) c.parts.stream().filter(p -> p instanceof Wireframe).skip(n).findFirst().get();
    }

    private static void assertBox(Wireframe w, int n, double x0, double y0, double x1, double y1) {
        double[] b = {1e9, 1e9, -1e9, -1e9};
        for (double[] p : w.wires.get(n)) {
            b = new double[] {Math.min(b[0], p[0]), Math.min(b[1], p[1]), Math.max(b[2], p[0]), Math.max(b[3], p[1])};
        }
        assertArrayEquals(new double[] {x0, y0, x1, y1}, b, 1e-9);
    }

    /** From (30, 0) to (70, 10). */
    private static DwgWipeout wipeout(long handle) {
        DwgWipeout w = inModelSpace(new DwgWipeout(), handle);
        w.setInsertionPoint(Point3D.of(30, 0, 0));
        w.setUVector(new double[] {40, 0, 0});
        w.setVVector(new double[] {0, 10, 0});
        w.setWidth(1);
        w.setHeight(1);
        w.setValue("DISPLAYPROPS", 7);
        return w;
    }

    private static java.awt.image.BufferedImage image(Drawing d) {
        Renderer r = new Renderer();
        r.scale = 1;
        return r.render(d);
    }

    private static long[] handles(Drawing d) {
        return d.modelSpace.stream().mapToLong(e -> e.handle).toArray();
    }

    /** Dash 6, gap 4. */
    private static io.dwg.entities.concrete.DwgLtype linetype() {
        io.dwg.entities.concrete.DwgLtype t = new io.dwg.entities.concrete.DwgLtype();
        t.setHandle(0x31);
        t.setName("DASHED");
        t.addDash(new io.dwg.entities.concrete.DwgLtype.Dash(6, 0, 0, 0, 1, 0, 0, null, null));
        t.addDash(new io.dwg.entities.concrete.DwgLtype.Dash(-4, 0, 0, 0, 1, 0, 0, null, null));
        return t;
    }

    /** The x of the starts and ends of the dashes, one unit per drawing unit. */
    private static void assertDashes(double[] expected, String svg) {
        Matcher path = Pattern.compile("<path d=\"([^\"]+)\"[^>]*stroke=\"#").matcher(svg);
        assertTrue(path.find());
        Matcher m = Pattern.compile("[ML]([-0-9.]+) ").matcher(path.group(1));
        List<Double> x = new ArrayList<>();
        while (m.find()) {
            x.add(Double.parseDouble(m.group(1)));
        }
        assertEquals(expected.length, x.size(), path.group(1));
        for (int i = 0; i < expected.length; i++) {
            assertEquals(expected[i], x.get(i) - x.get(0), 0.01, path.group(1));
        }
    }

    private static Drawing build(DwgObject... objects) {
        DocumentDrawing.Builder b = new DocumentDrawing.Builder();
        for (DwgObject o : objects) {
            b.accept(o);
        }
        Drawing d = b.build();
        assertEquals(0, d.failedCount);
        return d;
    }

    private static <T extends AbstractDwgEntity> T inModelSpace(T e, long handle) {
        e.setHandle(handle);
        e.setLayerHandle(DwgHandleRef.of(0x10));
        e.setEntityMode(Entity.MODE_MODEL_SPACE);
        return e;
    }

    private static DwgLine line(double x0, double y0, double x1, double y1) {
        DwgLine l = inModelSpace(new DwgLine(), 0x42);
        l.setStart(Point3D.of(x0, y0, 0));
        l.setEnd(Point3D.of(x1, y1, 0));
        return l;
    }

    private static DwgXLine xline(double x, double y, double dx, double dy) {
        DwgXLine l = inModelSpace(new DwgXLine(), 0x43);
        l.setStart(Point3D.of(x, y, 0));
        l.setDirection(Point3D.of(dx, dy, 0));
        return l;
    }

    private static DwgRay ray(double x, double y, double dx, double dy) {
        DwgRay l = inModelSpace(new DwgRay(), 0x44);
        l.setStart(Point3D.of(x, y, 0));
        l.setDirection(Point3D.of(dx, dy, 0));
        return l;
    }

    /** From (0, 0) to (10, 0), the miters along +Y. */
    private static DwgMLine mline(double[]... parameters) {
        DwgMLine m = inModelSpace(new DwgMLine(), 0x45);
        m.setOpenClosed(1);
        m.setMlineStyleHandle(DwgHandleRef.of(STYLE));
        for (int x = 0; x <= 10; x += 10) {
            m.addVertexData(new DwgMLine.Vertex(Point3D.of(x, 0, 0), Point3D.of(1, 0, 0), Point3D.of(0, 1, 0),
                    Arrays.asList(parameters), Arrays.asList(new double[0], new double[0])));
        }
        return m;
    }

    private static DwgMLineStyle mlineStyle(int flags) {
        DwgMLineStyle s = new DwgMLineStyle();
        s.setHandle(STYLE);
        s.setFlags(flags);
        s.addLine(new DwgMLineStyle.Line(0.5, new CmColor(1), 0, null));
        s.addLine(new DwgMLineStyle.Line(-0.5, new CmColor(256), 0, null));
        return s;
    }

    private static DwgLeader leader() {
        DwgLeader s = inModelSpace(new DwgLeader(), 0x46);
        s.addPoint(Point3D.of(0, 0, 0));
        s.addPoint(Point3D.of(50, 0, 0));
        s.setArrowheadOn(true);
        s.setValue("DIMSTYLE", DwgHandleRef.of(STYLE));
        return s;
    }

    private static DwgDimStyle dimStyle() {
        DwgDimStyle s = new DwgDimStyle();
        s.setHandle(STYLE);
        s.set("DIMASZ", 3.0);
        s.set("DIMTXT", 2.5);
        s.set("DIMGAP", 0.625);
        s.set("DIMSCALE", 2.0);
        return s;
    }

    private static Leader arrow(DwgLeader s) {
        return (Leader) build(s, dimStyle()).modelSpace.get(0);
    }

    private static DwgAttdef attdef(int flags, long block) {
        DwgText t = new DwgText();
        t.setInsertionPoint(new Point2D(3, 4));
        t.setHeight(2);
        t.setValue("value");
        DwgAttdef a = inModelSpace(new DwgAttdef(), 0x50);
        a.setTextData(t);
        a.setTag("TAG");
        a.setFlags(flags);
        if (block != 0) {
            a.setEntityMode(Entity.MODE_OWNED);
            a.setOwnerHandle(DwgHandleRef.of(block));
        }
        return a;
    }

    private static List<Entity> blockTexts(DwgAttdef a) {
        List<Entity> list = build(a).blockEntities.get(0x20L);
        assertNotNull(list);
        return list;
    }

    private static DwgVertexMesh meshVertex(double x, double y, int flags) {
        DwgVertexMesh v = inModelSpace(new DwgVertexMesh(), 0x60);
        v.setLocation(Point3D.of(x, y, 0));
        v.setFlags(flags);
        return v;
    }

    private static DwgMLeader textLeader() {
        Map<String, Object> line = new LinkedHashMap<>();
        line.put("POINTS", new ArrayList<Object>(Collections.singletonList(Point3D.of(0, 0, 0))));
        Map<String, Object> root = new LinkedHashMap<>();
        root.put("CONNECTION", Point3D.of(40, 20, 0));
        root.put("DIRECTION", Point3D.of(1, 0, 0));
        root.put("LANDINGDISTANCE", 4.0);
        root.put("LINES", new ArrayList<Object>(Collections.singletonList(line)));
        Map<String, Object> c = new LinkedHashMap<>();
        c.put("ROOTS", new ArrayList<Object>(Collections.singletonList(root)));
        c.put("HASTEXT", true);
        c.put("TEXT", "abc");
        c.put("TEXTHEIGHT", 5.0);
        c.put("LOCATION", Point3D.of(46, 22, 0));
        c.put("BASE", Point3D.of(44, 20, 0));
        c.put("LANDINGGAP", 2.0);
        c.put("ARROWSIZE", 3.0);
        DwgMLeader s = inModelSpace(new DwgMLeader(), 0x47);
        s.setValue("CONTEXT", c);
        s.setValue("LEADERTYPE", 1);
        s.setValue("DOGLEG", true);
        return s;
    }

    // --- measuring ---

    private static int[] size(Drawing d) {
        return new Renderer().imageSizeOf(d);
    }

    private static String svg(Drawing d) {
        Renderer r = new Renderer();
        r.scale = 1;
        return r.renderSvg(d);
    }

    private static int count(String s, String part) {
        return s.split(Pattern.quote(part), -1).length - 1;
    }

    /** The straight segments drawn, y up. */
    private static List<double[]> segments(Drawing d) {
        List<double[]> list = new ArrayList<>();
        Matcher m = SEGMENT.matcher(svg(d));
        while (m.find()) {
            double x0 = Double.parseDouble(m.group(1)), y0 = -Double.parseDouble(m.group(2));
            double x1 = Double.parseDouble(m.group(3)), y1 = -Double.parseDouble(m.group(4));
            list.add(new double[] {x0, y0, x1, y1});
        }
        return list;
    }

    private static void assertWire(Drawing d, double[][] expected) {
        double[][] wire = ((Wireframe) (d.modelSpace.get(0) instanceof Compound
                ? ((Compound) d.modelSpace.get(0)).parts.get(0) : d.modelSpace.get(0))).wires.get(0);
        assertEquals(expected.length, wire.length);
        for (int i = 0; i < expected.length; i++) {
            assertArrayEquals(expected[i], Arrays.copyOf(wire[i], 2), 1e-9, "point " + i);
        }
    }
}
