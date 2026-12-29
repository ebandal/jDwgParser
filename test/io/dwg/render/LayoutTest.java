package io.dwg.render;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.Color;
import java.awt.image.BufferedImage;

import org.junit.jupiter.api.Test;

import io.dwg.core.type.DwgHandleRef;
import io.dwg.core.type.Point3D;
import io.dwg.entities.concrete.DwgBlockHeader;
import io.dwg.entities.concrete.DwgLayout;
import io.dwg.entities.concrete.DwgLine;
import io.dwg.render.model.Drawing;
import io.dwg.render.model.Layer;
import io.dwg.render.model.Layout;
import io.dwg.render.model.entity.Circle;
import io.dwg.render.model.entity.Line;
import io.dwg.render.model.entity.Solid;
import io.dwg.render.model.entity.Viewport;
import io.dwg.sections.header.HeaderVariables;

/** Layouts (spec §20.4.84) and what their viewports (§20.4.38) show, on a sheet of 100 x 100 units. */
class LayoutTest {

    private static final long LAYER = 0x10, OTHER = 0x11;

    @Test
    void viewportShowsTheModelScaledAndTurned() {
        Viewport v = viewport();
        // 40 units of the model on 20 of the paper; the middle of the window is (10, 20) from the target
        v.viewHeight = 40;
        v.target = new double[] {100, 100, 0};
        v.viewCenter = new double[] {10, 20};
        assertInk(draw(v, square(110, 120)), 50, 50);
        // turned by a quarter first: (20, -10) from the target is then (10, 20)
        v.twist = Math.PI / 2;
        assertInk(draw(v, square(120, 90)), 50, 50);
        // 8 units of the model to the right are 4 on the paper
        v.twist = 0;
        assertInk(draw(v, square(118, 120)), 54, 50);
    }

    @Test
    void viewportCutsAtItsWindow() {
        BufferedImage i = draw(viewport(), line(-1000, 0, 1000, 0));
        assertTrue(ink(i, 45, 50));
        assertFalse(ink(i, 20, 50));
        assertFalse(ink(i, 80, 50));
    }

    @Test
    void viewportCutsAtItsClipEntity() {
        Viewport v = viewport();
        Circle c = new Circle();
        c.center = new double[] {50, 50, 0};
        c.radius = 5;
        c.extrusion = new double[] {0, 0, 1};
        c.layerHandle = LAYER;
        v.clip = c;
        BufferedImage i = draw(v, line(-1000, 0, 1000, 0));
        assertTrue(ink(i, 48, 50));
        assertFalse(ink(i, 57, 50));
        assertFalse(ink(i, 40, 50), "the rectangle is not drawn");
    }

    @Test
    void viewportOnAHiddenLayerShowsItsContentWithoutItsFrame() {
        for (int k = 0; k < 3; k++) {
            Drawing d = drawing(viewport(), square(0, 0));
            Layer l = d.layers.get(OTHER);
            d.layouts.get(0).entities.get(0).layerHandle = OTHER;
            l.off = k == 0;
            l.frozen = k == 1;
            l.plotted = k != 2;
            BufferedImage i = draw(d);
            assertInk(i, 50, 50);
            assertFalse(ink(i, 40, 50));
        }
    }

    @Test
    void viewportThatIsOffHasItsFrameOnly() {
        Viewport v = viewport();
        v.on = false;
        BufferedImage i = draw(v, square(0, 0));
        assertFalse(ink(i, 50, 50));
        assertTrue(ink(i, 40, 50));
    }

    @Test
    void layerCanBeFrozenInOneViewport() {
        Drawing d = drawing(viewport(), square(0, 0));
        d.modelSpace.get(0).layerHandle = OTHER;
        assertInk(draw(d), 50, 50);
        ((Viewport) d.layouts.get(0).entities.get(0)).frozenLayers.add(OTHER);
        assertFalse(ink(draw(d), 50, 50));
    }

    @Test
    void viewFromTheSideShowsTheModel() {
        Viewport v = viewport();
        v.direction = new double[] {-1, -1, 1};
        BufferedImage i = draw(v, line(-1000, 0, 1000, 0));
        // X goes to the right and up
        assertTrue(ink(i, 50 + 5, 50 + 5 / Math.sqrt(3)));
        assertFalse(ink(i, 80, 50 + 30 / Math.sqrt(3)), "cut at the window");
    }

    @Test
    void modelSpaceIsDrawnWithoutALayout() {
        Drawing d = drawing(viewport(), line(0, 0, 30, 10));
        Renderer r = new Renderer();
        r.scale = 1;
        r.margin = 0;
        assertEquals(30, r.render(d).getWidth());
        assertEquals(1, r.drawn);
    }

    @Test
    void entitiesOfThePaperSpaceBelongToTheActiveLayout() {
        // both blocks have the same name, as in files; the header tells which layout was active
        for (long active : new long[] {0x20, 0x21}) {
            HeaderVariables h = new HeaderVariables();
            h.set("BLOCK_RECORD_PAPER_SPACE", new DwgHandleRef(active));
            DocumentDrawing.Builder b = new DocumentDrawing.Builder().header(h);
            for (long k = 0x20; k <= 0x21; k++) {
                DwgBlockHeader block = new DwgBlockHeader();
                block.setHandle(k);
                block.setBlockName("*Paper_Space");
                block.setBasePoint(Point3D.ORIGIN);
                b.accept(block);
                DwgLayout l = new DwgLayout();
                l.setValue("LAYOUTNAME", "L" + k);
                l.setValue("TABORDER", (int) k);
                l.setValue("BLOCK", new DwgHandleRef(k));
                l.setValue("PAPERWIDTH", 210.0);
                l.setValue("PAPERHEIGHT", 297.0);
                l.setValue("LEFTMARGIN", 10.0);
                l.setValue("BOTTOMMARGIN", 20.0);
                l.setValue("PAPERUNITS", 1);
                l.setValue("PLOTROTATION", 1);
                b.accept(l);
            }
            DwgLine line = new DwgLine();
            line.setHandle(0x30);
            line.setEntityMode(1);
            line.setStart(Point3D.ORIGIN);
            line.setEnd(new Point3D(1, 1, 0));
            line.setLayerHandle(new DwgHandleRef(LAYER));
            b.accept(line);
            Drawing d = b.build();
            assertEquals(2, d.layouts.size());
            for (Layout l : d.layouts) {
                assertEquals(l.blockHandle == active ? 1 : 0, l.entities.size());
                // the paper is turned, and so are its margins
                assertArrayEquals(new double[] {-20, -10, 277, 200}, l.sheet, 1e-9);
            }
            assertNotNull(d.layout("l" + active));
        }
    }

    private static Viewport viewport() {
        Viewport v = new Viewport();
        v.center = new double[] {50, 50, 0};
        v.width = 20;
        v.height = 20;
        v.viewHeight = 20;
        v.layerHandle = LAYER;
        return v;
    }

    private static Solid square(double x, double y) {
        Solid s = new Solid();
        s.corners = new double[][] {{x - 2, y - 2}, {x + 2, y - 2}, {x - 2, y + 2}, {x + 2, y + 2}};
        s.extrusion = new double[] {0, 0, 1};
        s.layerHandle = LAYER;
        return s;
    }

    private static Line line(double x0, double y0, double x1, double y1) {
        Line l = new Line();
        l.start = new double[] {x0, y0, 0};
        l.end = new double[] {x1, y1, 0};
        l.layerHandle = LAYER;
        return l;
    }

    private static Drawing drawing(Viewport v, io.dwg.render.model.entity.Entity model) {
        Drawing d = new Drawing();
        for (long h : new long[] {LAYER, OTHER}) {
            Layer l = new Layer();
            l.handle = h;
            l.name = "" + h;
            l.color = 7;
            d.layers.put(h, l);
        }
        d.modelSpace.add(model);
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

    private static BufferedImage draw(Viewport v, io.dwg.render.model.entity.Entity model) {
        return draw(drawing(v, model));
    }

    private static BufferedImage draw(Drawing d) {
        BufferedImage i = renderer(d).render(d);
        assertEquals(400, i.getWidth());
        assertEquals(400, i.getHeight());
        return i;
    }

    private static void assertInk(BufferedImage i, double x, double y) {
        assertTrue(ink(i, x, y));
        assertFalse(ink(i, x + 3, y + 3), "the square is where it should be only");
    }

    /** Whether something is drawn within half a unit of a point of the sheet. */
    private static boolean ink(BufferedImage i, double x, double y) {
        int px = (int) (x * 4), py = (int) (400 - y * 4);
        for (int a = px - 2; a <= px + 2; a++) {
            for (int b = py - 2; b <= py + 2; b++) {
                if ((i.getRGB(a, b) & 0xFF) < 200) {
                    return true;
                }
            }
        }
        return false;
    }
}
