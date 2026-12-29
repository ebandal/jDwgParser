package io.dwg.render;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Duration;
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
import io.dwg.core.type.Point3D;
import io.dwg.entities.DwgObjectType;
import io.dwg.entities.XDataRecord;
import io.dwg.entities.concrete.DwgBlockHeader;
import io.dwg.entities.concrete.DwgDictionary;
import io.dwg.entities.concrete.DwgDictionaryVar;
import io.dwg.entities.concrete.DwgGenericObject;
import io.dwg.entities.concrete.DwgInsert;
import io.dwg.entities.concrete.DwgMLeader;
import io.dwg.entities.concrete.DwgScale;
import io.dwg.entities.concrete.DwgStyle;
import io.dwg.entities.concrete.DwgXrecord;
import io.dwg.render.model.BlockHeader;
import io.dwg.render.model.Drawing;
import io.dwg.render.model.Layer;
import io.dwg.render.model.entity.Entity;
import io.dwg.render.model.entity.Insert;
import io.dwg.render.model.entity.Leader;
import io.dwg.render.model.entity.Line;
import io.dwg.render.model.entity.MLeader;
import io.dwg.render.model.entity.Text;
import io.dwg.sections.header.HeaderVariables;

/** Where the blocks of MINSERT (spec §20.4.10) and the parts of MULTILEADER (§20.4.48, §20.4.86) are drawn. */
class BlockReferenceTest {

    private static final long BLOCK = 0x20;
    private static final Pattern SEGMENT =
            Pattern.compile("<path d=\"M([-0-9.]+) ([-0-9.]+)L([-0-9.]+) ([-0-9.]+)\"[^>]*stroke=\"(#[0-9a-f]+)\"");

    @Test
    void gridSpacingDoesNotScaleWithTheBlock() {
        Insert i = grid(2, 2);
        i.scale = new double[] {2, 3, 1};
        assertStarts(draw(i), new double[][] {{0, 0}, {7, 0}, {0, 11}, {7, 11}});
    }

    @Test
    void gridSpacingIsNotMirroredWithTheBlock() {
        Insert i = grid(2, 1);
        i.scale = new double[] {-1, 1, 1};
        assertStarts(draw(i), new double[][] {{0, 0}, {7, 0}});
    }

    @Test
    void gridTurnsWithTheBlock() {
        Insert i = grid(2, 2);
        i.scale = new double[] {2, 3, 1};
        i.rotation = Math.PI / 2;
        assertStarts(draw(i), new double[][] {{0, 0}, {0, 7}, {-11, 0}, {-11, 7}});
    }

    @Test
    void hugeGridOfADamagedFileEnds() {
        Drawing d = drawing(grid(65535, 65535));
        Renderer r = new Renderer();
        assertTimeoutPreemptively(Duration.ofSeconds(60), () -> assertNotNull(r.imageSizeOf(d)));
        assertEquals(100_001, r.drawn);
    }

    @Test
    void gridOfAnEmptyBlockIsOneMissingBlock() {
        Drawing d = drawing(grid(65535, 65535));
        d.blockEntities.clear();
        Renderer r = new Renderer();
        assertTimeoutPreemptively(Duration.ofSeconds(10), () -> r.imageSizeOf(d));
        assertEquals(1, r.missingBlocks);
    }

    // --- clipped block references (spec §20.4.94) ---

    @Test
    void clipStaysWithTheBlockWhenItIsMoved() {
        Insert i = clipped(filter(new double[][] {{12, -1}, {14, 1}}), null);
        // clipped when the block was at (10, 0) and seen from a system 2 to the left
        assertFalse(i.clipInverted);
        assertPoints(i.clip, new double[][] {{0, -1}, {2, -1}, {2, 1}, {0, 1}});
    }

    @Test
    void clipThatIsOffDoesNotCount() {
        DwgGenericObject f = filter(new double[][] {{0, 0}, {1, 1}});
        f.setValue("DISPLAYBOUNDARY", 0);
        assertNull(clipped(f, null).clip);
    }

    @Test
    void invertedClipIsThatOfItsRecordUnlessTheBoundaryWasChanged() {
        double[][] way = {{12, 0}, {13, 0}, {13, 1}, {20, 1}, {20, 9}, {0, 9}, {0, 1}, {13, 1}};
        DwgXrecord x = new DwgXrecord();
        x.addItem(new XDataRecord(102, "ACAD_INVERTEDCLIP_ROUNDTRIP"));
        x.addItem(new XDataRecord(10, Point3D.of(12, 0, 0)));
        x.addItem(new XDataRecord(10, Point3D.of(13, 5, 0)));
        x.addItem(new XDataRecord(102, "ACAD_INVERTEDCLIP_ROUNDTRIP_COMPARE"));
        for (double[] p : way) {
            x.addItem(new XDataRecord(10, Point3D.of(p[0], p[1], 0)));
        }
        Insert i = clipped(filter(way), x);
        assertTrue(i.clipInverted);
        assertPoints(i.clip, new double[][] {{0, 0}, {1, 0}, {1, 5}, {0, 5}});
        way[4][0] = 21;
        i = clipped(filter(way), x);
        assertFalse(i.clipInverted);
        assertEquals(8, i.clip.length);
    }

    @Test
    void onlyWhatIsInTheClipIsDrawn() {
        Insert i = grid(1, 1);
        i.scale = new double[] {100, 1, 1};                 // a line from 0 to 100
        i.clip = new double[][] {{0.25, -1}, {0.5, -1}, {0.5, 1}, {0.25, 1}};
        assertRuns(i, 25, 50);
        i.clipInverted = true;
        assertRuns(i, 0, 25, 50, 100);
        i.columnCount = 2;                                  // the clip is that of the whole grid
        i.columnSpacing = 50;
        assertRuns(i, 0, 25, 50, 150);
    }

    @Test
    void whatIsClippedAwayDoesNotCountForTheSizeOfThePicture() {
        Insert i = grid(1, 1);
        i.scale = new double[] {100, 1, 1};
        Renderer r = new Renderer();
        r.scale = 1;
        int whole = r.imageSizeOf(drawing(i))[0];
        i.clip = new double[][] {{0.25, -1}, {0.5, -1}, {0.5, 1}, {0.25, 1}};
        assertEquals(75, whole - r.imageSizeOf(drawing(i))[0], 1);
        i.clip = new double[][] {{2, 2}, {3, 2}, {3, 3}};
        assertNull(r.imageSizeOf(drawing(i)));
    }

    @Test
    void vectorFilesHaveTheClipRoundTheBlock() {
        Insert i = grid(1, 1);
        i.clip = new double[][] {{0.25, -1}, {0.5, -1}, {0.5, 1}, {0.25, 1}};
        String svg = svg(drawing(i));
        assertTrue(svg.contains("<clipPath id=\"c1\">"));
        assertTrue(svg.indexOf("<g clip-path=\"url(#c1)\">") < svg.indexOf("stroke=\"#"));
        assertEquals(svg.split("<g[ >]").length, svg.split("</g>").length, "each group is closed");
    }

    // --- the paths of external references ---

    @Test
    void xrefIsThePathOfItsFile() {
        Text t = xrefText(xref(), header(), null);
        assertEquals("Xref ..\\plans\\a.dwg", t.text);
        assertArrayEquals(new double[] {4, 5, 0}, t.insertion, 0.0);
        assertEquals(2.5, t.height, 0.0);
        assertEquals(0x50, t.styleHandle);
        assertEquals(0x11, t.layerHandle, "the current layer");
        assertEquals(4, t.color, "the current color");
        assertEquals(1.0, t.widthFactor, 0.0);
    }

    @Test
    void xrefPathOfAnAnnotativeStyleHasTheAnnotationScale() {
        assertEquals(2.5 * 55, xrefText(xref(), header(), style(1)).height, 1e-9);
        assertEquals(2.5, xrefText(xref(), header(), style(0)).height, 1e-9);
    }

    @Test
    void xrefThatIsNotLoadedAndNoLabelDrawNothing() {
        DwgBlockHeader b = xref();
        b.setLoaded(false);
        assertNull(xrefText(b, header(), null));
        DocumentDrawing.Builder builder = new DocumentDrawing.Builder().header(header()).xrefLabel(null);
        builder.accept(xref());
        assertTrue(builder.build().entitiesOf(BLOCK).isEmpty());
    }

    @Test
    void xrefPathIsNotClipped() {
        Insert i = grid(1, 1);
        i.clip = new double[][] {{0.25, -1}, {0.5, -1}, {0.5, 1}, {0.25, 1}};
        Drawing d = drawing(i);
        d.blocks.get(BLOCK).xrefPath = "a.dwg";
        assertFalse(svg(d).contains("clip-path"));
    }

    /** What the block has on other layers is drawn when the layer of the reference is off, not when it is frozen. */
    @Test
    void blockOnALayerThatIsOffShowsItsOtherLayers() {
        Insert i = grid(1, 1);
        Drawing d = drawing(i);
        Layer zero = layer(0x10, "0"), own = layer(0x11, "OWN"), other = layer(0x12, "OTHER");
        for (Layer l : new Layer[] {zero, own, other}) {
            d.layers.put(l.handle, l);
        }
        Line onOther = new Line();
        onOther.start = new double[] {0, 5, 0};
        onOther.end = new double[] {3, 5, 0};
        onOther.color = 7;
        onOther.layerHandle = other.handle;
        d.blockEntities.get(BLOCK).get(0).layerHandle = zero.handle;
        d.blockEntities.get(BLOCK).add(onOther);
        i.layerHandle = own.handle;
        assertEquals(2, segments(d).size());
        own.off = true;
        assertEquals(1, segments(d).size());
        assertSegment(segments(d).get(0), 3, 0);
        own.off = false;
        own.frozen = true;
        assertNull(new Renderer().imageSizeOf(d));
    }

    /** One stored point: the arrow end. The line goes on to the connection point, then the landing. */
    @Test
    void leaderLineEndsAtTheConnectionPoint() {
        MLeader m = read(multileader(1, line(Point3D.of(1, 2, 0))));
        assertEquals(2, m.lines.size());
        assertPoints(m.lines.get(0), new double[][] {{1, 2}, {10, 20}});
        assertPoints(m.lines.get(1), new double[][] {{10, 20}, {14, 20}});
    }

    @Test
    void bendsComeBetweenArrowAndConnection() {
        MLeader m = read(multileader(1, line(Point3D.of(1, 2, 0), Point3D.of(5, 6, 0))));
        assertPoints(m.lines.get(0), new double[][] {{1, 2}, {5, 6}, {10, 20}});
    }

    @Test
    void noLandingWithoutDogleg() {
        DwgMLeader s = multileader(1, line(Point3D.of(1, 2, 0)));
        s.setValue("DOGLEG", false);
        assertEquals(1, read(s).lines.size());
    }

    @Test
    void invisibleLeaderHasNoLinesAndSplineLeaderIsACurve() {
        DwgMLeader hidden = multileader(0, line(Point3D.of(1, 2, 0)));
        blockContent(hidden, new double[16]);
        assertTrue(read(hidden).lines.isEmpty());
        assertEquals(1, read(multileader(2, line(Point3D.of(1, 2, 0)))).lines.get(0).pathType);
    }

    @Test
    void lineOverridesCountOnlyWhenFlagged() {
        Map<String, Object> line = line(Point3D.of(1, 2, 0));
        line.put("LEADERTYPE", 2);
        line.put("COLOR", new CmColor(5));
        line.put("OVERRIDES", 0);
        Leader plain = read(multileader(1, line)).lines.get(0);
        assertEquals(0, plain.pathType);
        assertEquals(3, plain.color);
        line.put("OVERRIDES", 3);
        Leader overridden = read(multileader(1, line)).lines.get(0);
        assertEquals(1, overridden.pathType);
        assertEquals(5, overridden.color);
    }

    /** The matrix is stored by rows: a block turned by 90 degrees must not turn by -90. */
    @Test
    void blockMatrixIsByRows() {
        DwgMLeader s = multileader(0);
        blockContent(s, new double[] {0, -2, 0, 30, 2, 0, 0, 40, 0, 0, 2, 0, 0, 0, 0, 1});
        assertSegment(draw(read(s)).get(0), 0, 2);
    }

    /** With a matrix of zeros, the location, rotation, scale and the base point of the block give the place. */
    @Test
    void zeroMatrixFallsBackToLocationRotationAndScale() {
        DwgMLeader s = multileader(1, line(Point3D.of(150, 50, 0)));
        s.context().put("BLOCKROTATION", Math.PI / 2);
        blockContent(s, new double[16]);
        Drawing d = drawing(read(s));
        d.blocks.get(BLOCK).basePoint = new double[] {4, 0, 0};
        // block (0,0)-(1,0), base (4,0), scale 2, turned 90 degrees: from (150, 42) to (150, 44)
        double[] leader = null;
        double[] block = null;
        for (double[] p : segments(d)) {
            if (Math.abs(p[2] - p[0]) < 1e-6) {
                block = p;
            } else if (Math.abs(p[3] - p[1]) > 1) {
                leader = p;
            }
        }
        assertNotNull(block);
        assertNotNull(leader);
        assertEquals(0, block[0] - leader[0], 0.02);
        assertEquals(-8, block[1] - leader[1], 0.02);
        assertSegment(block, 0, 2);
    }

    @Test
    void partsUseTheirOwnColors() {
        DwgMLeader s = multileader(1, line(Point3D.of(1, 2, 0)));
        s.setValue("LEADERCOLOR", new CmColor(1));
        s.context().put("BLOCKCOLOR", new CmColor(0));
        blockContent(s, new double[] {1, 0, 0, 30, 0, 1, 0, 40, 0, 0, 1, 0, 0, 0, 0, 1});
        MLeader m = read(s);
        m.color = 2;
        Drawing d = drawing(m);
        d.blockEntities.get(BLOCK).get(0).color = Entity.COLOR_BYBLOCK;
        String svg = svg(d);
        assertTrue(svg.contains("#ff0000"), "the leader lines in LEADERCOLOR");
        assertTrue(svg.contains("#ffff00"), "the BYBLOCK block in the color of the MULTILEADER");
    }

    // --- building and measuring ---

    private static Insert grid(int columns, int rows) {
        Insert i = new Insert();
        i.insertion = new double[] {0, 0, 0};
        i.scale = new double[] {1, 1, 1};
        i.extrusion = new double[] {0, 0, 1};
        i.blockHandle = BLOCK;
        i.columnCount = columns;
        i.rowCount = rows;
        i.columnSpacing = 7;
        i.rowSpacing = 11;
        return i;
    }

    private static Layer layer(long handle, String name) {
        Layer l = new Layer();
        l.handle = handle;
        l.name = name;
        l.color = 7;
        return l;
    }

    /** The last height of a style counts, not TEXTSIZE or its fixed height. */
    @Test
    void xrefPathIsAsHighAsTheLastTextOfTheStyle() {
        DwgStyle s = style(0);
        s.setLastHeight(6);
        s.setFixedHeight(9);
        s.setWidth(0.5);
        assertEquals(6, xrefText(xref(), header(), s).height, 0.0);
        assertEquals(1.0, xrefText(xref(), header(), s).widthFactor, 0.0);
    }

    private static DwgStyle style(int annotative) {
        DwgStyle s = new DwgStyle();
        s.setHandle(0x50);
        s.addXData(new XDataRecord(1001, "ACAD"));
        s.addXData(new XDataRecord(1070, (short) 0));
        s.addXData(new XDataRecord(1001, "AcadAnnotative"));
        s.addXData(new XDataRecord(1000, "AnnotativeData"));
        s.addXData(new XDataRecord(1070, (short) 1));
        s.addXData(new XDataRecord(1070, (short) annotative));
        return s;
    }

    private static DwgBlockHeader xref() {
        DwgBlockHeader b = new DwgBlockHeader();
        b.setHandle(BLOCK);
        b.setBlockName("a");
        b.setFlags(4);
        b.setBasePoint(Point3D.of(4, 5, 0));
        b.setXrefPath("..\\plans\\a.dwg");
        return b;
    }

    private static HeaderVariables header() {
        HeaderVariables h = new HeaderVariables();
        h.set("TEXTSIZE", 2.5);
        h.set("TEXTSTYLE", DwgHandleRef.of(0x50));
        h.set("CLAYER", DwgHandleRef.of(0x11));
        h.set("CECOLOR", new CmColor(4));
        return h;
    }

    /** What is drawn for an xref in a drawing with the annotation scale 1:55, or null. */
    private static Text xrefText(DwgBlockHeader xref, HeaderVariables header, DwgStyle style) {
        DocumentDrawing.Builder b = new DocumentDrawing.Builder();
        b.accept(xref);
        b.accept(dictionary(0x60, "CANNOSCALE", 0x61));
        DwgDictionaryVar current = new DwgDictionaryVar();
        current.setHandle(0x61);
        current.setVarValue("1:55");
        b.accept(current);
        DwgScale scale = new DwgScale();
        scale.setHandle(0x62);
        scale.setScaleName("1:55");
        scale.setPaperUnits(1);
        scale.setDrawingUnits(55);
        b.accept(scale);
        if (style != null) {
            b.accept(style);
        }
        Drawing d = b.header(header).build();
        assertEquals(0, d.failedCount);
        return d.entitiesOf(BLOCK).isEmpty() ? null : (Text) d.entitiesOf(BLOCK).get(0);
    }

    /** A clip boundary set when the block was at (10, 0), in a system 2 to the left of WCS. */
    private static DwgGenericObject filter(double[][] boundary) {
        List<Point3D> points = new ArrayList<>();
        for (double[] p : boundary) {
            points.add(Point3D.of(p[0], p[1], 0));
        }
        DwgGenericObject f = new DwgGenericObject(DwgObjectType.UNKNOWN);
        f.setClassName("SPATIAL_FILTER");
        f.setHandle(0x33);
        f.setValue("CLIPBOUNDARY", points);
        f.setValue("DISPLAYBOUNDARY", 1);
        f.setValue("INVERSEBLOCKTRANSFORM", new double[] {1, 0, 0, -10, 0, 1, 0, 0, 0, 0, 1, 0});
        f.setValue("CLIPTRANSFORM", new double[] {1, 0, 0, 2, 0, 1, 0, 0, 0, 0, 1, 0});
        return f;
    }

    private static DwgDictionary dictionary(long handle, String name, long entry) {
        DwgDictionary d = new DwgDictionary();
        d.setHandle(handle);
        d.addEntry(name, DwgHandleRef.of(entry));
        return d;
    }

    /** A block reference with that filter, now at (500, 0), as it is drawn. */
    private static Insert clipped(DwgGenericObject filter, DwgXrecord roundTrip) {
        DwgInsert s = new DwgInsert();
        s.setHandle(0x30);
        s.setLayerHandle(DwgHandleRef.of(0x10));
        s.setEntityMode(Entity.MODE_MODEL_SPACE);
        s.setInsertionPoint(Point3D.of(500, 0, 0));
        s.setBlockHeaderHandle(DwgHandleRef.of(BLOCK));
        s.setXDicHandle(DwgHandleRef.of(0x31));
        DocumentDrawing.Builder b = new DocumentDrawing.Builder();
        b.accept(s);
        b.accept(dictionary(0x31, "ACAD_FILTER", 0x32));
        b.accept(dictionary(0x32, "SPATIAL", 0x33));
        if (roundTrip != null) {
            filter.setXDicHandle(DwgHandleRef.of(0x34));
            roundTrip.setHandle(0x35);
            b.accept(dictionary(0x34, "ACAD_XREC_ROUNDTRIP", 0x35));
            b.accept(roundTrip);
        }
        b.accept(filter);
        Drawing d = b.build();
        assertEquals(0, d.failedCount);
        return (Insert) d.modelSpace.get(0);
    }

    /** The parts of the line of the block that are seen: from, to, from, to ... */
    private static void assertRuns(Insert i, int... expected) {
        Drawing d = drawing(i);
        Line ruler = new Line();                            // from x = 0 on, below the block
        ruler.start = new double[] {0, -20, 0};
        ruler.end = new double[] {150, -20, 0};
        ruler.color = 7;
        d.modelSpace.add(ruler);
        Renderer r = new Renderer();
        r.scale = 1;
        java.awt.image.BufferedImage image = r.render(d);
        List<Integer> runs = new ArrayList<>();
        int zero = -1;
        for (int y = image.getHeight() - 1; y >= 0; y--) {
            List<Integer> row = new ArrayList<>();
            boolean on = false;
            for (int x = 0; x < image.getWidth(); x++) {
                if (image.getRGB(x, y) != image.getRGB(0, 0) != on) {
                    on = !on;
                    row.add(x);
                }
            }
            if (!row.isEmpty() && zero < 0) {
                zero = row.get(0);
                y -= 5;                                     // past the ruler
            } else if (!row.isEmpty()) {
                runs = row;
                break;
            }
        }
        assertEquals(expected.length, runs.size(), runs.toString());
        for (int k = 0; k < expected.length; k++) {
            assertEquals(expected[k], runs.get(k) - zero, 2.0, runs.toString());
        }
    }

    private static void assertPoints(double[][] actual, double[][] expected) {
        assertEquals(expected.length, actual.length);
        for (int i = 0; i < expected.length; i++) {
            assertArrayEquals(expected[i], actual[i], 1e-9, "point " + i);
        }
    }

    private static Map<String, Object> line(Point3D... points) {
        Map<String, Object> line = new LinkedHashMap<>();
        line.put("POINTS", new ArrayList<Object>(Arrays.asList(points)));
        return line;
    }

    /** A MULTILEADER with one root: connection (10, 20), landing 4 to the right, green lines. */
    @SafeVarargs
    private static DwgMLeader multileader(int leaderType, Map<String, Object>... lines) {
        Map<String, Object> root = new LinkedHashMap<>();
        root.put("CONNECTION", Point3D.of(10, 20, 0));
        root.put("DIRECTION", Point3D.of(1, 0, 0));
        root.put("LANDINGDISTANCE", 4.0);
        root.put("LINES", new ArrayList<Object>(Arrays.asList(lines)));
        Map<String, Object> context = new LinkedHashMap<>();
        context.put("ROOTS", new ArrayList<Object>(Collections.singletonList(root)));
        DwgMLeader s = new DwgMLeader();
        s.setLayerHandle(DwgHandleRef.of(0x10));
        s.setEntityMode(Entity.MODE_MODEL_SPACE);
        s.setValue("CONTEXT", context);
        s.setValue("LEADERTYPE", leaderType);
        s.setValue("LEADERCOLOR", new CmColor(3));
        s.setValue("DOGLEG", true);
        return s;
    }

    private static void blockContent(DwgMLeader s, double[] matrix) {
        Map<String, Object> c = s.context();
        c.put("HASTEXT", false);
        c.put("HASBLOCK", true);
        c.put("BLOCK", DwgHandleRef.of(BLOCK));
        c.put("BLOCKLOCATION", Point3D.of(150, 50, 0));
        c.put("BLOCKSCALE", Point3D.of(2, 2, 2));
        c.put("BLOCKMATRIX", matrix);
    }

    private static MLeader read(DwgMLeader s) {
        DocumentDrawing.Builder b = new DocumentDrawing.Builder();
        b.accept(s);
        Drawing d = b.build();
        assertEquals(0, d.failedCount);
        return (MLeader) d.modelSpace.get(0);
    }

    /** A drawing of one entity, and the block: a line from (0, 0) to (1, 0). */
    private static Drawing drawing(Entity e) {
        Line line = new Line();
        line.start = new double[] {0, 0, 0};
        line.end = new double[] {1, 0, 0};
        line.color = 7;
        BlockHeader block = new BlockHeader();
        block.handle = BLOCK;
        block.name = "B";
        block.basePoint = new double[] {0, 0, 0};
        Drawing d = new Drawing();
        d.blocks.put(BLOCK, block);
        d.blockEntities.put(BLOCK, new ArrayList<>(Collections.singletonList(line)));
        d.modelSpace.add(e);
        return d;
    }

    private static List<double[]> draw(Entity e) {
        return segments(drawing(e));
    }

    private static String svg(Drawing d) {
        Renderer r = new Renderer();
        r.scale = 1;
        return r.renderSvg(d);
    }

    /** The straight segments drawn, one unit per drawing unit, y up; the origin is not kept. */
    private static List<double[]> segments(Drawing d) {
        List<double[]> list = new ArrayList<>();
        Matcher m = SEGMENT.matcher(svg(d));
        while (m.find()) {
            list.add(new double[] {Double.parseDouble(m.group(1)), -Double.parseDouble(m.group(2)),
                    Double.parseDouble(m.group(3)), -Double.parseDouble(m.group(4))});
        }
        assertTrue(!list.isEmpty(), "nothing was drawn");
        return list;
    }

    private static void assertSegment(double[] s, double dx, double dy) {
        assertEquals(dx, s[2] - s[0], 0.02);
        assertEquals(dy, s[3] - s[1], 0.02);
    }

    /** The starts of the segments relative to the first one. */
    private static void assertStarts(List<double[]> segments, double[][] expected) {
        assertEquals(expected.length, segments.size());
        for (int i = 0; i < expected.length; i++) {
            assertEquals(expected[i][0], segments.get(i)[0] - segments.get(0)[0], 0.02, "x of cell " + i);
            assertEquals(expected[i][1], segments.get(i)[1] - segments.get(0)[1], 0.02, "y of cell " + i);
        }
    }

    private static void assertPoints(Leader l, double[][] expected) {
        assertEquals(expected.length, l.points.length);
        for (int i = 0; i < expected.length; i++) {
            assertArrayEquals(expected[i], Arrays.copyOf(l.points[i], 2), 1e-12, "point " + i);
        }
    }
}
