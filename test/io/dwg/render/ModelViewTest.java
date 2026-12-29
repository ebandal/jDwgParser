package io.dwg.render;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.dwg.render.model.BlockHeader;
import io.dwg.render.model.Drawing;
import io.dwg.render.model.Layer;
import io.dwg.render.model.Layout;
import io.dwg.render.model.Linetype;
import io.dwg.render.model.entity.Circle;
import io.dwg.render.model.entity.Dimension;
import io.dwg.render.model.entity.Entity;
import io.dwg.render.model.entity.Hatch;
import io.dwg.render.model.entity.InfiniteLine;
import io.dwg.render.model.entity.Insert;
import io.dwg.render.model.entity.Line;
import io.dwg.render.model.entity.LwPolyline;
import io.dwg.render.model.entity.Picture;
import io.dwg.render.model.entity.Solid;
import io.dwg.render.model.entity.Spline;
import io.dwg.render.model.entity.Viewport;
import java.awt.Color;
import java.awt.image.BufferedImage;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Viewports that do not look from above, on a sheet of 100 x 100 units: a window of 60 x 60 in its
 * middle that shows the origin of the model in (50, 50), one to one.
 */
class ModelViewTest {
    private static final long LAYER = 0x10, BLOCK = 0x30, DASHED = 0x40;
    private static final double[] FRONT = {0, -1, 0}, BELOW = {0, 0, -1}, CORNER = {1, -1, 1};
    @TempDir
    Path dir;

    @Test
    void frontViewShowsHeights() {
        Drawing d = drawing(FRONT, line(10, 5, 0, 10, 5, 20));
        BufferedImage i = draw(d);
        assertTrue(ink(i, 60, 52) && ink(i, 60, 68));
        assertFalse(ink(i, 60, 72));
        assertFalse(ink(i, 60, 48));
    }

    @Test
    void axesOfTheViewFollowTheArbitraryAxisAlgorithm() {
        // X of the paper is Z x direction, but Y x direction when that is nearly Z
        assertTrue(ink(draw(drawing(CORNER, line(0, 0, 0, 10, 10, 0))), 50 + 10 * Math.sqrt(2) - 1, 50));
        assertTrue(ink(draw(drawing(CORNER, line(0, 0, 0, 0, 0, 20))), 50, 50 + 20 * Math.sqrt(2.0 / 3) - 1));
        assertTrue(ink(draw(drawing(BELOW, line(5, 0, 0, 20, 0, 0))), 35, 50), "seen from below, X goes to the left");
        assertTrue(ink(draw(drawing(new double[] {0.01, 0.01, 1}, line(5, 0, 0, 20, 0, 0))), 65, 50));
        assertTrue(ink(draw(drawing(new double[] {0, -0.02, 1}, line(5, 0, 0, 20, 0, 0))), 65, 50));
        assertTrue(ink(draw(drawing(new double[] {0, 0.02, 1}, line(5, 0, 0, 20, 0, 0))), 35, 50));
    }

    @Test
    void twistTargetAndCenterCount() {
        Drawing d = drawing(FRONT, line(110, 5, 30, 125, 5, 30));
        Viewport v = view(d);
        v.target = new double[] {100, 0, 30};
        assertTrue(ink(draw(d), 70, 50));
        v.twist = Math.PI / 2;
        assertTrue(ink(draw(d), 50, 70));
        v.viewCenter = new double[] {5, 0};
        assertTrue(ink(draw(d), 45, 70));
    }

    @Test
    void solidIsFilledOnlyWhenSeenStraight() {
        Solid s = new Solid();
        s.corners = new double[][] {{-10, -10}, {10, -10}, {-10, 10}, {10, 10}};
        s.extrusion = new double[] {0, 0, 1};
        assertTrue(ink(draw(drawing(BELOW, s)), 55, 55));
        BufferedImage i = draw(drawing(CORNER, s));
        assertFalse(ink(i, 50, 50));
        assertTrue(ink(i, 50, 50 + 20 / Math.sqrt(6) * 1.0), "the corner (-10, 10)");
        s.thickness = 20;
        assertTrue(ink(draw(drawing(CORNER, s)), 50, 50 + 20 / Math.sqrt(6) + 10 * Math.sqrt(2.0 / 3)), "its upright edge");
    }

    @Test
    void widePolylineIsItsEdgesUnlessSeenStraight() {
        LwPolyline p = new LwPolyline();
        p.points = new double[][] {{-15, 0}, {15, 0}};
        p.bulges = new double[0];
        p.constWidth = 12;
        assertTrue(ink(draw(drawing(BELOW, p)), 55, 53));
        BufferedImage i = draw(drawing(new double[] {0, -1, 1}, p));
        double edge = 6 / Math.sqrt(2);
        assertTrue(ink(i, 55, 50 + edge) && ink(i, 55, 50 - edge));
        assertFalse(ink(i, 55, 50));
    }

    @Test
    void hatchIsFilledFromEverySide() {
        Hatch h = new Hatch();
        h.solidFill = true;
        h.extrusion = new double[] {0, 0, 1};
        Hatch.Loop l = new Hatch.Loop();
        l.polyline = l.closed = true;
        l.vertices = new double[][] {{-10, -10, 0}, {10, -10, 0}, {10, 10, 0}, {-10, 10, 0}};
        h.loops.add(l);
        assertTrue(ink(draw(drawing(CORNER, h)), 50, 50));
        assertTrue(ink(draw(drawing(FRONT, h)), 55, 50), "a line when seen from its edge");
        h.solidFill = false;
        Hatch.PatternLine line = new Hatch.PatternLine();
        line.offsetY = 8;
        line.dashes = new double[0];
        h.pattern.add(line);
        BufferedImage i = draw(drawing(new double[] {0, -1, 1}, h));
        assertTrue(ink(i, 50, 50) && ink(i, 50, 50 + 8 / Math.sqrt(2)));
        assertFalse(ink(i, 50, 50 + 4 / Math.sqrt(2)));
    }

    @Test
    void thicknessGivesSides() {
        Line l = line(-10, 0, 0, 10, 0, 0);
        l.thickness = 15;
        BufferedImage i = draw(drawing(FRONT, l));
        assertTrue(ink(i, 50, 65) && ink(i, 40, 57) && ink(i, 60, 57));
        assertFalse(ink(i, 50, 57));
        Circle c = new Circle();
        c.center = new double[] {0, 0, 0};
        c.radius = 20;
        c.thickness = -10;
        Drawing d = drawing(FRONT, c);
        assertTrue(ink(draw(d), 45, 40));
        // 4 * ceil(2.22 * sqrt(20)) = 40 lines at its side, from Z = 0 to -10. From the front they stand in 21
        // places, those at the back behind the others; counted in the SVG, as pictures differ between Java versions
        java.util.regex.Matcher side = java.util.regex.Pattern
                .compile("M([0-9.]+) 200L\\1 240(?![0-9.])|M([0-9.]+) 240L\\2 200(?![0-9.])").matcher(renderer(d).renderSvg(d));
        java.util.Set<Long> places = new java.util.TreeSet<>();
        while (side.find()) {
            places.add(Math.round(Double.parseDouble(side.group(1) != null ? side.group(1) : side.group(2)) * 10));
        }
        assertEquals(21, places.size());
    }

    @Test
    void dashesAreAsLongAsOnThePaperOrInTheModel() {
        Line l = line(0, 0, 0, 24, 0, 0);
        l.ltypeFlags = 3;
        l.ltypeHandle = DASHED;
        l.ltypeScale = 1;
        double[] slanted = {1, -1, 0};              // the line is 17 long on the paper
        Drawing d = drawing(slanted, l);
        Linetype t = new Linetype();
        t.dashes = new double[] {4, -4};
        d.linetypes.put(DASHED, t);
        assertEquals(2, gaps(draw(d)));
        d.paperLinetypeScale = false;
        assertEquals(3, gaps(draw(d)));
        // a curve in space
        Spline s = new Spline();
        s.degree = 1;
        s.knots = new double[] {0, 0, 1, 1};
        s.controlPoints = new double[][] {{0, 0, 0}, {24, 0, 0}};
        s.ltypeFlags = 3;
        s.ltypeHandle = DASHED;
        d.modelSpace.set(0, s);
        s.layerHandle = LAYER;
        assertEquals(3, gaps(draw(d)));
    }

    private static int gaps(BufferedImage i) {
        int gaps = 0;
        boolean was = false;
        for (int x = 200; x < 200 + 68; x++) {
            boolean ink = ink(i, x / 4.0, 50);
            gaps += was && !ink ? 1 : 0;
            was = ink;
        }
        return gaps;
    }

    @Test
    void blocksArePlacedInSpace() {
        Insert n = new Insert();
        n.blockHandle = BLOCK;
        n.insertion = new double[] {10, 0, 5};
        n.scale = new double[] {1, 1, 2};
        n.extrusion = new double[] {0, 0, 1};
        Drawing d = drawing(FRONT, n);
        block(d, line(0, 0, 0, 0, 0, 8));
        BufferedImage i = draw(d);
        assertTrue(ink(i, 60, 56) && ink(i, 60, 70));
        assertFalse(ink(i, 60, 74));
        // clipped to X from -1 to 1 of the block: seen along its Z axis, whatever the height
        d.blockEntities.put(BLOCK, new ArrayList<>(Arrays.asList(line(-8, 0, 3, 8, 0, 3))));
        n.clip = new double[][] {{-1, -1}, {4, -1}, {4, 1}, {-1, 1}};
        d.blockEntities.get(BLOCK).get(0).layerHandle = LAYER;
        i = draw(d);
        assertTrue(ink(i, 60, 61) && ink(i, 63, 61));
        assertFalse(ink(i, 66, 61));
        assertFalse(ink(i, 57, 61));
        n.clipInverted = true;
        i = draw(d);
        assertTrue(ink(i, 66, 61) && ink(i, 57, 61));
        assertFalse(ink(i, 61.5, 61));
    }

    @Test
    void dimensionIsDrawnInItsPlane() {
        Dimension m = new Dimension();
        m.blockHandle = BLOCK;
        m.extrusion = new double[] {0, -1, 0};      // X stays, Y is up
        m.elevation = 7;
        Drawing d = drawing(FRONT, m);
        block(d, line(5, 10, 0, 20, 10, 0));
        assertTrue(ink(draw(d), 65, 60));
        view(d).direction = new double[] {0, 0, 1};
        assertTrue(ink(draw(d), 65, 43), "from above, at Y = -7");
    }

    @Test
    void perspectiveMakesWhatIsNearLarger() {
        Drawing d = drawing(new double[] {0, -100, 0}, line(-10, 0, 0, 10, 0, 0));
        Viewport v = view(d);
        v.perspective = true;
        // the diagonal of the window, 84.85, shows 42 / lens * distance
        v.lens = 42.0 * 100 / Math.hypot(60, 60);
        BufferedImage i = draw(d);
        assertTrue(ink(i, 59, 50));
        assertFalse(ink(i, 62, 50));
        d.modelSpace.set(0, line(-10, -50, 10, 10, -50, 10));       // half as far from the eye
        i = draw(d);
        assertTrue(ink(i, 69, 70));
        assertFalse(ink(i, 72, 70));
        v.lens *= 2;
        d.modelSpace.set(0, line(-10, 0, 0, 10, 0, 0));
        assertTrue(ink(draw(d), 69, 50));
    }

    @Test
    void whatIsBehindTheEyeIsNotSeen() {
        Drawing d = drawing(new double[] {0, -100, 0}, line(5, -300, 0, 5, 100, 0));
        Viewport v = view(d);
        v.perspective = true;
        v.lens = 42.0 * 100 / Math.hypot(60, 60);
        BufferedImage i = draw(d);
        // from the far end, half as large, out of the window to the right
        assertTrue(ink(i, 53, 50) && ink(i, 75, 50));
        assertFalse(ink(i, 45, 50));
        d.modelSpace.set(0, line(5, -300, 0, 5, -200, 0));
        assertFalse(ink(draw(d), 60, 50));
        InfiniteLine x = new InfiniteLine();
        x.base = new double[] {5, -300, 0};
        x.direction = new double[] {0, 1, 0};
        x.layerHandle = LAYER;
        d.modelSpace.set(0, x);
        i = draw(d);
        assertTrue(ink(i, 51, 50) && ink(i, 75, 50));
        assertFalse(ink(i, 45, 50));
        x.ray = true;
        x.direction = new double[] {0, -1, 0};
        assertFalse(ink(draw(d), 60, 50));
    }

    @Test
    void perspectiveFromAboveIsNotAPlan() {
        Drawing d = drawing(new double[] {0, 0, 100}, line(-10, 5, 50, 10, 5, 50));
        view(d).perspective = true;
        view(d).lens = 42.0 * 100 / Math.hypot(60, 60);
        assertTrue(ink(draw(d), 69, 60));
    }

    @Test
    void picturesStandInSpace() throws Exception {
        BufferedImage two = new BufferedImage(2, 1, BufferedImage.TYPE_INT_RGB);
        two.setRGB(0, 0, 0xFF0000);
        two.setRGB(1, 0, 0x0000FF);
        ImageIO.write(two, "png", dir.resolve("two.png").toFile());
        Picture p = new Picture();
        p.origin = new double[] {-10, 0, 0};        // upright, 20 x 10
        p.u = new double[] {10, 0, 0};
        p.v = new double[] {0, 0, 10};
        p.width = 2;
        p.height = 1;
        p.path = "two.png";
        Drawing d = drawing(new double[] {0, -100, 0}, p);
        for (boolean perspective : new boolean[] {false, true}) {
            view(d).perspective = perspective;
            view(d).lens = 42.0 * 100 / Math.hypot(60, 60);
            Renderer r = renderer(d);
            r.imageFolders.add(dir);
            BufferedImage i = r.render(d);
            assertEquals(0xFFFF0000, i.getRGB(45 * 4, 400 - 55 * 4));
            assertEquals(0xFF0000FF, i.getRGB(55 * 4, 400 - 55 * 4));
            assertEquals(0xFFFFFFFF, i.getRGB(55 * 4, 400 - 65 * 4));
        }
    }

    @Test
    void shadedViewportsAreCounted() {
        Drawing d = drawing(CORNER, line(0, 0, 0, 10, 0, 0));
        view(d).shaded = true;
        Renderer r = renderer(d);
        r.render(d);
        assertEquals(1, r.shadedViewports);
        view(d).direction = new double[3];          // damaged: nothing is seen
        assertFalse(ink(draw(d), 55, 50));
    }

    @Test
    void endlessLinesReachTheirVanishingPoint() {
        Viewport v = view(drawing(new double[] {0, -100, 0}, line(0, 0, 0, 1, 0, 0)));
        Camera parallel = new Camera(v);
        assertArrayEquals(new double[] {50, 50, 1, 0, 0}, parallel.endless(new double[3], new double[] {1, 0, 0}, false), 1e-9);
        v.perspective = true;
        v.lens = 42;
        Camera c = new Camera(v);
        double[] away = c.endless(new double[] {5, 0, 0}, new double[] {1, 1, 0}, true);
        assertNotNull(away);
        assertEquals(50 + 5 * c.scale, away[0], 1e-9);
        assertEquals(50 + 100 * c.scale, away[0] + away[2], 1e-9);
        assertNull(c.endless(new double[] {0, -200, 0}, new double[] {0, -1, 0}, true));
    }

    private static Line line(double x0, double y0, double z0, double x1, double y1, double z1) {
        Line l = new Line();
        l.start = new double[] {x0, y0, z0};
        l.end = new double[] {x1, y1, z1};
        l.layerHandle = LAYER;
        return l;
    }

    private static void block(Drawing d, Entity content) {
        BlockHeader b = new BlockHeader();
        b.handle = BLOCK;
        b.name = "B";
        b.basePoint = new double[3];
        d.blocks.put(BLOCK, b);
        List<Entity> list = new ArrayList<>();
        list.add(content);
        d.blockEntities.put(BLOCK, list);
    }

    private static Viewport view(Drawing d) {
        return (Viewport) d.layouts.get(0).entities.get(0);
    }

    private static Drawing drawing(double[] direction, Entity model) {
        Drawing d = new Drawing();
        Layer layer = new Layer();
        layer.handle = LAYER;
        layer.name = "L";
        layer.color = 7;
        d.layers.put(LAYER, layer);
        model.layerHandle = LAYER;
        model.color = Entity.COLOR_BYLAYER;
        d.modelSpace.add(model);
        Viewport v = new Viewport();
        v.center = new double[] {50, 50, 0};
        v.width = v.height = v.viewHeight = 60;
        v.direction = direction;
        v.layerHandle = LAYER;
        Layout l = new Layout();
        l.name = "A";
        l.sheet = new double[] {0, 0, 100, 100};
        l.millimetres = 1;
        l.entities.add(v);
        d.layouts.add(l);
        return d;
    }

    private static Renderer renderer(Drawing d) {
        Renderer r = new Renderer();
        r.layout = d.layouts.get(0);
        r.scale = 4;
        r.background = Color.WHITE;
        r.foreground = Color.BLACK;
        return r;
    }

    private static BufferedImage draw(Drawing d) {
        return renderer(d).render(d);
    }

    /** Whether something is drawn within a quarter of a unit of a point of the sheet. */
    private static boolean ink(BufferedImage i, double x, double y) {
        int px = (int) Math.round(x * 4), py = (int) Math.round(400 - y * 4);
        for (int a = px - 1; a <= px + 1; a++) {
            for (int b = py - 1; b <= py + 1; b++) {
                if ((i.getRGB(a, b) & 0xFF) < 200) {
                    return true;
                }
            }
        }
        return false;
    }
}
