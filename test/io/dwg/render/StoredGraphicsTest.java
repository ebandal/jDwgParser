package io.dwg.render;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.Color;
import java.awt.image.BufferedImage;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Random;

import org.junit.jupiter.api.Test;

import io.dwg.core.type.CmColor;
import io.dwg.core.type.DwgHandleRef;
import io.dwg.entities.DwgObjectType;
import io.dwg.entities.concrete.DwgLayer;
import io.dwg.entities.concrete.DwgMesh;
import io.dwg.entities.concrete.DwgTableControl;
import io.dwg.render.model.Drawing;
import io.dwg.render.model.entity.Compound;
import io.dwg.render.model.entity.Entity;
import io.dwg.render.model.entity.InfiniteLine;
import io.dwg.render.model.entity.LwPolyline;
import io.dwg.render.model.entity.Polyline;
import io.dwg.render.model.entity.Text;
import io.dwg.render.model.entity.Wireframe;

/** Entities drawn by the graphics stored with them (spec chapter 29). */
class StoredGraphicsTest {

    private static final double E = 1e-9;

    /** A chunk: its type and its Integer, Double and byte[] values. */
    private static byte[] chunk(int type, Object... values) {
        ByteBuffer b = ByteBuffer.allocate(4096).order(ByteOrder.LITTLE_ENDIAN);
        b.putInt(0).putInt(type);
        for (Object v : values) {
            if (v instanceof Integer) {
                b.putInt((Integer) v);
            } else if (v instanceof Double) {
                b.putDouble((Double) v);
            } else {
                b.put((byte[]) v);
            }
        }
        b.putInt(0, b.position());
        return Arrays.copyOf(b.array(), b.position());
    }

    private static byte[] graphics(byte[]... chunks) {
        int size = 8;
        for (byte[] c : chunks) {
            size += c.length;
        }
        ByteBuffer b = ByteBuffer.allocate(size).order(ByteOrder.LITTLE_ENDIAN);
        b.putInt(size).putInt(chunks.length);
        for (byte[] c : chunks) {
            b.put(c);
        }
        return b.array();
    }

    private static List<Entity> parts(byte[]... chunks) {
        StoredGraphics s = StoredGraphics.read(graphics(chunks));
        assertNotNull(s);
        return s.entity().parts;
    }

    private static byte[] line(double x0, double y0, double x1, double y1) {
        return chunk(6, 2, x0, y0, 0.0, x1, y1, 0.0);
    }

    private static List<double[]> points(Entity e) {
        return ((Polyline) e).points;
    }

    private static byte[] padded(String s, Charset charset) {
        byte[] b = s.getBytes(charset);
        int end = b.length + (charset == StandardCharsets.UTF_16LE ? 2 : 1);
        return Arrays.copyOf(b, (end + 3) / 4 * 4);
    }

    @Test
    void curvesBecomePoints() {
        List<Entity> p = parts(
                chunk(2, 1.0, 2.0, 0.0, 5.0, 0.0, 0.0, 1.0),
                chunk(4, 0.0, 0.0, 0.0, 2.0, 0.0, 0.0, 1.0, 1.0, 0.0, 0.0, Math.PI / 2, 0),
                chunk(5, 1.0, 0.0, 0.0, 0.0, 1.0, 0.0, -1.0, 0.0, 0.0, 0),
                chunk(44, 0.0, 0.0, 0.0, 0.0, 0.0, 1.0, 4.0, 2.0, 0.0, Math.PI / 2, Math.PI / 2, 0));
        for (double[] q : points(p.get(0))) {
            assertEquals(5.0, Math.hypot(q[0] - 1.0, q[1] - 2.0), E);
        }
        assertArrayEquals(new double[] { 0.0, 2.0, 0.0 }, last(p.get(1)), E);
        assertArrayEquals(new double[] { -1.0, 0.0, 0.0 }, last(p.get(2)), E);
        // the major axis of the ellipse points up
        assertArrayEquals(new double[] { 0.0, 4.0, 0.0 }, points(p.get(3)).get(0), E);
        assertArrayEquals(new double[] { -2.0, 0.0, 0.0 }, last(p.get(3)), E);
    }

    private static double[] last(Entity e) {
        return points(e).get(points(e).size() - 1);
    }

    @Test
    void traitsApplyToWhatFollows() {
        byte[] square = chunk(7, 4, 0.0, 0.0, 0.0, 1.0, 0.0, 0.0, 1.0, 1.0, 0.0, 0.0, 1.0, 0.0);
        List<Entity> p = parts(line(0, 0, 1, 0), chunk(14, 3), line(0, 0, 1, 0), chunk(22, 0xC3000009),
                chunk(18, 0), line(0, 0, 1, 0), chunk(22, 0xC2102030), chunk(18, 0x7FFF), chunk(20, 1), square,
                chunk(22, 0xC0000000), chunk(20, 2), square);
        assertEquals(Entity.COLOR_BYBLOCK, p.get(0).color);         // that of the entity
        assertEquals(3, p.get(1).color);
        assertEquals(9, p.get(2).color);
        assertTrue(p.get(2) instanceof Wireframe);                  // continuous
        assertEquals(Entity.TRUE_COLOR | 0x102030, p.get(3).color);
        assertTrue(((Wireframe) p.get(3)).filled);
        assertEquals(Entity.COLOR_BYLAYER, p.get(4).color);
        assertEquals(5, points(p.get(4)).size());                   // the outline, closed
    }

    @Test
    void transformsMoveWhatIsBetweenPushAndPop() {
        byte[] move = chunk(29, 2.0, 0.0, 0.0, 10.0, 0.0, 2.0, 0.0, 20.0, 0.0, 0.0, 2.0, 0.0, 0.0, 0.0, 0.0, 1.0);
        List<Entity> p = parts(move, line(1, 1, 2, 1), move, line(1, 1, 2, 1), chunk(31), chunk(31), line(1, 1, 2, 1),
                chunk(12, 0.0, 0.0, 0.0, 1.0, 1.0, 0.0));
        assertArrayEquals(new double[] { 12.0, 22.0, 0.0 }, points(p.get(0)).get(0), E);
        assertArrayEquals(new double[] { 34.0, 64.0, 0.0 }, points(p.get(1)).get(0), E);
        assertArrayEquals(new double[] { 1.0, 1.0, 0.0 }, points(p.get(2)).get(0), E);
        assertArrayEquals(new double[] { 1.0, 1.0, 0.0 }, ((InfiniteLine) p.get(3)).direction, E);
    }

    @Test
    void meshesAndShellsShowTheirEdges() {
        Object[] corners = { 0.0, 0.0, 0.0, 1.0, 0.0, 0.0, 0.0, 1.0, 0.0, 1.0, 1.0, 0.0 };
        List<Object> mesh = new ArrayList<>(Arrays.asList(2, 2));
        mesh.addAll(Arrays.asList(corners));
        assertEquals(4, parts(chunk(8, mesh.toArray())).size());
        List<Object> shell = new ArrayList<>(Arrays.asList((Object) 4));
        shell.addAll(Arrays.asList(corners));
        shell.addAll(Arrays.asList(8, 3, 0, 1, 3, 3, 0, 3, 2));
        assertEquals(6, parts(chunk(9, shell.toArray())).size());
        assertEquals(2, parts(chunk(20, 1), chunk(9, shell.toArray())).size());
        // edge colors, then visibilities: the diagonal is hidden
        shell.addAll(Arrays.asList(0x41, 1, 1, 1, 1, 1, 1, 1, 1, 0, 0, 1, 1));
        assertEquals(4, parts(chunk(9, shell.toArray())).size());
    }

    @Test
    void textsKeepTheirPlaceAndFont() {
        // a normal down: the x axis of its coordinate system is -X
        byte[] text = chunk(38, 5.0, 7.0, 3.0, 0.0, 0.0, -1.0, 0.0, 1.0, 0.0, padded("\uAC00b?", StandardCharsets.UTF_16LE),
                2, 0, 2.5, 0.5, 0.1, 1.0, 0, 0, 0, 0, 0, 1, 0, 0, 34, padded("Arial", StandardCharsets.UTF_16LE),
                padded("", StandardCharsets.UTF_16LE), padded("", StandardCharsets.UTF_16LE));
        Text t = (Text) parts(text).get(0);
        assertEquals("\uAC00b", t.text);
        assertArrayEquals(new double[] { -5.0, 7.0 }, t.insertion, E);
        assertEquals(-3.0, t.elevation, E);
        assertEquals(Math.PI / 2, t.rotation, E);
        assertEquals(2.5, t.height);
        assertEquals("Arial", t.style.fontFamily);
        assertTrue(t.style.bold);
        Charset korean = Charset.forName("MS949");
        StoredGraphics s = StoredGraphics.read(graphics(chunk(10, 0.0, 0.0, 0.0, 0.0, 0.0, 1.0, 1.0, 0.0, 0.0, 1.0, 1.0, 0.0,
                padded("\uAC00", korean))));
        s.complete(korean, new ArrayList<>());
        assertEquals("\uAC00", ((Text) s.entity().parts.get(0)).text);
    }

    @Test
    void polylineDataIsReadAsThatOfAnLwPolyline() throws Exception {
        io.dwg.core.io.BitWriter w = new io.dwg.core.io.BitWriter(io.dwg.core.version.DwgVersion.R2000);
        w.writeBitShort(16);
        w.writeBitLong(2);
        w.writeBitLong(2);
        w.write2RawDouble(0.0, 0.0);
        w.writeDD(2.0, 0.0);
        w.writeDD(0.0, 0.0);
        w.writeBitDouble(1.0);
        w.writeBitDouble(0.0);
        byte[] data = w.toByteArray();
        LwPolyline e = (LwPolyline) parts(chunk(33, data.length, data, new byte[3])).get(0);
        assertArrayEquals(new double[] { 2.0, 0.0 }, e.points[1], E);
        byte[] twice = chunk(30, 2.0, 0.0, 0.0, 0.0, 0.0, 2.0, 0.0, 0.0, 0.0, 0.0, 2.0, 0.0, 0.0, 0.0, 0.0, 1.0);
        List<double[]> arc = points(parts(twice, chunk(33, data.length, data, new byte[3])).get(0));
        // a bulge of 1 from left to right: the half circle below
        assertArrayEquals(new double[] { 2.0, -2.0, 0.0 }, arc.get(arc.size() / 2), E);
        assertArrayEquals(new double[] { 4.0, 0.0, 0.0 }, arc.get(arc.size() - 1), E);
    }

    @Test
    void layersAreThoseOfTheLayerTable() {
        DocumentDrawing.Builder b = new DocumentDrawing.Builder();
        DwgTableControl table = new DwgTableControl(DwgObjectType.LAYER_CONTROL);
        table.addEntry(new DwgHandleRef(0x20));
        table.addEntry(new DwgHandleRef(0x10));
        b.accept(layer(0x10, 1));
        b.accept(layer(0x20, 5));
        DwgMesh mesh = new DwgMesh();
        mesh.setHandle(0x30);
        mesh.setEntityMode(2);
        mesh.setLayerHandle(new DwgHandleRef(0x20));
        mesh.setGraphicData(graphics(chunk(14, 256), line(0, 0, 10, 0), chunk(16, 1), line(0, 5, 10, 5)));
        b.accept(mesh);
        b.accept(table);
        Drawing d = b.build();
        Compound c = (Compound) d.modelSpace.get(0);
        assertEquals(0L, c.parts.get(0).layerHandle);
        assertEquals(0x10L, c.parts.get(1).layerHandle);
        Renderer r = new Renderer();
        r.imageSize = 100;
        BufferedImage image = r.render(d);
        boolean red = false, blue = false;
        for (int y = 0; y < image.getHeight(); y++) {
            for (int x = 0; x < image.getWidth(); x++) {
                Color q = new Color(image.getRGB(x, y));
                red |= q.getRed() > 60 && q.getBlue() < 50;
                blue |= q.getBlue() > 60 && q.getRed() < 50;
            }
        }
        assertTrue(red && blue);
    }

    private static DwgLayer layer(long handle, int color) {
        DwgLayer l = new DwgLayer();
        l.setHandle(handle);
        l.setName("L" + handle);
        l.setColor(CmColor.fromIndex(color));
        return l;
    }

    @Test
    void damagedGraphicsAreLeftOut() {
        assertNull(StoredGraphics.read(null));
        assertNull(StoredGraphics.read(new byte[8]));
        assertNull(StoredGraphics.read(graphics(chunk(14, 3))));                    // nothing to see
        assertNull(StoredGraphics.read(graphics(chunk(6, 1 << 28, 0.0))));
        assertNull(StoredGraphics.read(graphics(chunk(8, 1 << 16, 1 << 16))));
        byte[] good = graphics(chunk(20, 1), line(0, 0, 1, 1), chunk(5, 1.0, 0.0, 0.0, 0.0, 1.0, 0.0, -1.0, 0.0, 0.0, 0),
                chunk(9, 3, 0.0, 0.0, 0.0, 1.0, 0.0, 0.0, 1.0, 1.0, 0.0, 4, 3, 0, 1, 2, 0, 0, 0));
        Random random = new Random(1);
        for (int i = 0; i < 20000; i++) {
            byte[] b = good.clone();
            for (int k = 0; k <= random.nextInt(4); k++) {
                b[random.nextInt(b.length)] = (byte) random.nextInt();
            }
            StoredGraphics.read(b);                                                 // must not throw
        }
    }
}
