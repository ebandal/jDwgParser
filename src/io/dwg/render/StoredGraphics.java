package io.dwg.render;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Deque;
import java.util.List;

import io.dwg.core.io.BitStreamReader;
import io.dwg.core.io.ByteBufferBitInput;
import io.dwg.core.version.DwgVersion;
import io.dwg.entities.concrete.DwgLwPolyline;
import io.dwg.render.model.TextStyle;
import io.dwg.render.model.entity.Compound;
import io.dwg.render.model.entity.Entity;
import io.dwg.render.model.entity.InfiniteLine;
import io.dwg.render.model.entity.LwPolyline;
import io.dwg.render.model.entity.Polyline;
import io.dwg.render.model.entity.Text;
import io.dwg.render.model.entity.Wireframe;
import io.dwg.sections.objects.readers.LwPolylineObjectReader;

/**
 * The picture an entity is stored with (spec chapter 29, proxy entity graphics), for the entities whose
 * own data the specification does not describe: MESH, the surfaces, HELIX and the objects of other
 * applications.
 *
 * Settled on the samples, where the spec is silent or differs: a color (22) is a CMC value, with C0
 * BYLAYER, C1 BYBLOCK, C2 RGB or C3 index in its high byte; the matrix of a transform (29) has its
 * translation in the fourth column; 44, which the spec does not have, is an elliptical arc (center,
 * normal, major and minor radius, start and end angle, angle of the major axis: those of a surface are
 * the ELLIPSE it was made from); only a fill of 1 is on, 2 is off too.
 *
 * A layer (16) is an index into the records of the LAYER_CONTROL: where their order is not that of the
 * handles, only this gives the entity's own layer.
 *
 * Not drawn: clipping (27), lineweights (23) and unknown chunks.
 */
final class StoredGraphics {

    private static final int CIRCLE = 2, CIRCLE_3_POINTS = 3, ARC = 4, ARC_3_POINTS = 5, POLYLINE = 6, POLYGON = 7,
            MESH = 8, SHELL = 9, TEXT = 10, TEXT2 = 11, XLINE = 12, RAY = 13, COLOR = 14, LAYER = 16,
            LINETYPE = 18, FILL = 20,
            TRUE_COLOR = 22, PUSH_TRANSFORM = 29, PUSH_TRANSFORM_2 = 30, POP_TRANSFORM = 31,
            POLYLINE_WITH_NORMAL = 32, LWPOLYLINE = 33, UNICODE_TEXT = 36, UNICODE_TEXT2 = 38, ELLIPTICAL_ARC = 44;

    private static final int LINETYPE_BYLAYER = 0x7FFF, LINETYPE_BYBLOCK = 0x7FFE;
    /** Bits of the primitive flags of a shell. */
    private static final int COLORS = 1, LAYERS = 2, LINETYPES = 4, MARKERS = 0x20, VISIBILITIES = 0x40;
    private static final double STEP = Math.PI / 72;

    private final Compound target = new Compound();
    /** The texts read as ISO 8859-1, until the code page of the drawing is known. */
    private final List<Text> codePageTexts = new ArrayList<>();
    private final Deque<double[]> transforms = new ArrayDeque<>();
    private int color = Entity.COLOR_BYBLOCK;       // until a color is given: that of the entity
    private int layer = -1;                         // the index of the layer, -1 until one is given
    private final List<Integer> layers = new ArrayList<>();     // per part
    private boolean linetype = true;
    private boolean fill;

    private StoredGraphics() {
    }

    /** What {@code graphics} show, or null when they show nothing or are not as chapter 29 describes them. */
    static StoredGraphics read(byte[] graphics) {
        if (graphics == null || graphics.length <= 8) {
            return null;
        }
        StoredGraphics s = new StoredGraphics();
        try {
            ByteBuffer b = little(graphics, 0, graphics.length);
            b.getInt();                             // the size of all
            int count = b.getInt();
            int at = b.position();
            for (int i = 0; i < count; i++) {
                int size = b.getInt(at);
                if (size < 8 || size > graphics.length - at) {
                    return null;
                }
                s.chunk(b.getInt(at + 4), little(graphics, at + 8, size - 8));
                at += size;
            }
        } catch (RuntimeException e) {
            return null;
        }
        return s.target.parts.isEmpty() ? null : s;
    }

    Compound entity() {
        return target;
    }

    /**
     * Completes the parts when the whole drawing is known.
     *
     * @param charset      of its code page
     * @param layerHandles the records of its LAYER_CONTROL
     */
    void complete(Charset charset, List<Long> layerHandles) {
        for (int i = 0; i < layers.size(); i++) {
            int index = layers.get(i);
            if (index >= 0 && index < layerHandles.size()) {
                target.parts.get(i).layerHandle = layerHandles.get(index);
            }
        }
        for (Text t : codePageTexts) {
            t.text = new String(t.text.getBytes(StandardCharsets.ISO_8859_1), charset);
        }
    }

    private static ByteBuffer little(byte[] b, int from, int length) {
        return ByteBuffer.wrap(b, from, length).slice().order(ByteOrder.LITTLE_ENDIAN);
    }

    private void chunk(int type, ByteBuffer b) {
        switch (type) {
            case CIRCLE: {
                double[] center = triple(b);
                double radius = b.getDouble();
                double[][] axes = axes(triple(b));
                lines(arc(center, scaled(axes[0], radius), scaled(axes[1], radius), 0.0, 2 * Math.PI));
                break;
            }
            case CIRCLE_3_POINTS:
                lines(DocumentDrawing.wirePoints(2, points(b, 3)));
                break;
            case ARC: {
                double[] center = triple(b);
                double radius = b.getDouble();
                double[] normal = unit(triple(b)), start = unit(triple(b));
                lines(arc(center, scaled(start, radius), scaled(cross(normal, start), radius), 0.0, b.getDouble()));
                break;
            }
            case ARC_3_POINTS:
                lines(DocumentDrawing.wirePoints(3, points(b, 3)));
                break;
            case ELLIPTICAL_ARC: {
                double[] center = triple(b);
                double[][] axes = axes(triple(b));
                double major = b.getDouble(), minor = b.getDouble(), start = b.getDouble(), end = b.getDouble();
                double tilt = b.getDouble();
                double[] x = sum(scaled(axes[0], Math.cos(tilt)), scaled(axes[1], Math.sin(tilt)));
                double[] y = sum(scaled(axes[0], -Math.sin(tilt)), scaled(axes[1], Math.cos(tilt)));
                lines(arc(center, scaled(x, major), scaled(y, minor), start, end - start));
                break;
            }
            case POLYLINE:
            case POLYLINE_WITH_NORMAL:
                lines(points(b, b.getInt()));
                break;
            case POLYGON:
                area(points(b, b.getInt()));
                break;
            case MESH:
                mesh(b.getInt(), b.getInt(), b);
                break;
            case SHELL:
                shell(b);
                break;
            case TEXT:
            case TEXT2:
            case UNICODE_TEXT:
            case UNICODE_TEXT2:
                text(type, b);
                break;
            case XLINE:
            case RAY: {
                InfiniteLine e = new InfiniteLine();
                double[][] p = placed(points(b, 2));
                e.base = p[0];
                e.direction = minus(p[1], p[0]);
                e.ray = type == RAY;
                add(e);
                break;
            }
            case LWPOLYLINE:
                lwPolyline(b);
                break;
            case COLOR:
                color = b.getInt() & 0x1FF;
                break;
            case TRUE_COLOR:
                color = cmc(b.getInt());
                break;
            case LAYER:
                layer = b.getInt();
                break;
            case LINETYPE: {
                int index = b.getInt();
                // -1 and -2 in the spec, 7FFF and 7FFE in the samples; another one has not been identified: continuous
                linetype = index == -1 || index == -2 || index == LINETYPE_BYLAYER || index == LINETYPE_BYBLOCK;
                break;
            }
            case FILL:
                fill = b.getInt() == 1;
                break;
            case PUSH_TRANSFORM:
            case PUSH_TRANSFORM_2: {
                double[] m = new double[16];
                for (int i = 0; i < 16; i++) {
                    m[i] = b.getDouble();
                }
                transforms.push(transforms.isEmpty() ? m : product(transforms.peek(), m));
                break;
            }
            case POP_TRANSFORM:
                transforms.poll();
                break;
            default:
                break;                              // extents, markers ..., and what the spec does not have
        }
    }

    private static int cmc(int value) {
        switch (value >>> 24) {
            case 0xC0:
                return Entity.COLOR_BYLAYER;
            case 0xC1:
                return Entity.COLOR_BYBLOCK;
            case 0xC2:
                return Entity.TRUE_COLOR | value & 0xFFFFFF;
            case 0xC3:
                return value & 0xFF;
            default:                                // red, green, blue as the spec has them
                return Entity.TRUE_COLOR | (value & 0xFF) << 16 | value & 0xFF00 | value >> 16 & 0xFF;
        }
    }

    private void add(Entity e) {
        e.color = color;
        target.parts.add(e);
        layers.add(layer);
    }

    /** A chain of points, with the linetype of the entity or continuous. */
    private void lines(double[][] points) {
        if (points.length == 0) {
            return;
        }
        double[][] p = placed(points);
        if (linetype) {
            Polyline e = new Polyline();
            e.threeD = true;
            e.points.addAll(Arrays.asList(p));
            add(e);
        } else {
            Wireframe e = new Wireframe();
            e.wires.add(p);
            add(e);
        }
    }

    private void area(double[][] points) {
        if (points.length < 2) {
            return;
        }
        double[][] closed = Arrays.copyOf(points, points.length + 1);
        closed[points.length] = points[0];
        if (!fill) {
            lines(closed);
            return;
        }
        Wireframe e = new Wireframe();
        e.filled = true;
        e.wires.add(placed(closed));
        add(e);
    }

    private void mesh(int rows, int columns, ByteBuffer b) {
        double[][] p = points(b, Math.multiplyExact(rows, columns));
        for (int r = 0; r < rows; r++) {
            lines(Arrays.copyOfRange(p, r * columns, (r + 1) * columns));
        }
        for (int c = 0; c < columns; c++) {
            double[][] line = new double[rows][];
            for (int r = 0; r < rows; r++) {
                line[r] = p[r * columns + c];
            }
            lines(line);
        }
    }

    /** The faces filled, or the edges that are not invisible. */
    private void shell(ByteBuffer b) {
        double[][] p = points(b, b.getInt());
        int entries = b.getInt();
        if (entries < 0 || entries > b.remaining() / 4) {
            throw new IllegalArgumentException("face entries");
        }
        List<double[][]> faces = new ArrayList<>();
        int edges = 0;
        for (int i = 0; i < entries; ) {
            int n = Math.abs(b.getInt());
            if (n > entries - ++i) {
                throw new IllegalArgumentException("face");
            }
            double[][] face = new double[n][];
            for (int k = 0; k < n; k++) {
                face[k] = p[b.getInt()];
            }
            faces.add(face);
            i += n;
            edges += n;
        }
        if (fill) {
            for (double[][] face : faces) {
                area(face);
            }
            return;
        }
        int flags = b.remaining() >= 4 ? b.getInt() : 0;
        int before = Integer.bitCount(flags & (COLORS | LAYERS | LINETYPES | MARKERS));
        int visibilities = (flags & VISIBILITIES) == 0 ? -1 : b.position() + 4 * edges * before;
        int edge = 0;
        for (double[][] face : faces) {
            for (int k = 0; k < face.length; k++, edge++) {
                if (visibilities < 0 || b.getInt(visibilities + 4 * edge) != 0) {
                    lines(new double[][] { face[k], face[(k + 1) % face.length] });
                }
            }
        }
    }

    private void text(int type, ByteBuffer b) {
        double[] start = triple(b), normal = triple(b), direction = triple(b);
        boolean unicode = type == UNICODE_TEXT || type == UNICODE_TEXT2;
        Text e = new Text();
        TextStyle style = new TextStyle();
        if (type == TEXT || type == UNICODE_TEXT) {
            size(e, b);
            e.text = string(b, unicode);
        } else {
            e.text = string(b, unicode);
            int length = b.getInt();
            if (length >= 0 && length < e.text.length()) {
                e.text = e.text.substring(0, length);
            }
            b.getInt();                             // "raw"
            size(e, b);
            b.getDouble();                          // tracking; then backwards, upside down, vertical, lines: not drawn
            b.position(b.position() + 20);
            if (unicode) {
                style.bold = b.getInt() != 0;
                style.italic = b.getInt() != 0;
                b.position(b.position() + 8);       // charset, pitch and family
                style.fontFamily = string(b, true);
            }
            style.fontFile = string(b, unicode);
            style.bigFontFile = string(b, unicode);
            if (!unicode && style.fontFile.indexOf('.') < 0) {
                style.fontFamily = style.fontFile;  // see ProxyGraphics: a name without extension is a type face
            }
        }
        e.style = style;
        if (!unicode) {
            codePageTexts.add(e);
        }
        if (!transforms.isEmpty()) {
            double[] m = transforms.peek();
            double before = length(direction);
            double[][] axes = axes(normal);
            start = point(m, start);
            direction = vector(m, direction);
            normal = cross(vector(m, axes[0]), vector(m, axes[1]));
            e.height *= before > 0.0 ? length(direction) / before : 1.0;
        }
        double[][] axes = axes(normal);
        e.extrusion = normal;
        e.insertion = new double[] { dot(start, axes[0]), dot(start, axes[1]) };
        e.alignment = e.insertion.clone();
        e.elevation = dot(start, unit(normal));
        e.rotation = Math.atan2(dot(direction, axes[1]), dot(direction, axes[0]));
        add(e);
    }

    private static void size(Text e, ByteBuffer b) {
        e.height = b.getDouble();
        e.widthFactor = b.getDouble();
        e.oblique = b.getDouble();
    }

    /** A string ended by a zero and padded to 4 bytes. */
    private static String string(ByteBuffer b, boolean unicode) {
        int from = b.position(), step = unicode ? 2 : 1;
        StringBuilder s = new StringBuilder();
        for (int c; (c = unicode ? b.getChar() : b.get() & 0xFF) != 0; ) {
            s.append((char) c);
        }
        int length = (s.length() + 1) * step;
        b.position(Math.min(b.limit(), from + (length + 3) / 4 * 4));
        return s.toString();
    }

    /** The data of an LWPOLYLINE in the form of R2000 and later: not yet checked against a file of R13 or R14. */
    private void lwPolyline(ByteBuffer b) {
        int size = b.getInt();
        if (size < 0 || size > b.remaining()) {
            throw new IllegalArgumentException("polyline size");
        }
        byte[] data = new byte[size];
        b.get(data);
        DwgLwPolyline s = new DwgLwPolyline();
        LwPolylineObjectReader.readData(s, new BitStreamReader(new ByteBufferBitInput(data), DwgVersion.R2010),
                DwgVersion.R2010);
        if (s.vertices().isEmpty()) {
            return;
        }
        LwPolyline e = DocumentDrawing.lwPolyline(s);
        if (transforms.isEmpty()) {
            add(e);
            return;
        }
        double[][] axes = axes(e.extrusion);
        int n = e.points.length;
        List<double[]> points = new ArrayList<>();
        points.add(world(axes, e.points[0][0], e.points[0][1], e.elevation));
        for (int i = 0; i < (e.isClosed() ? n : n - 1); i++) {
            double[] p = e.points[i], q = e.points[(i + 1) % n];
            double bulge = i < e.bulges.length ? e.bulges[i] : 0.0;
            double[] end = world(axes, q[0], q[1], e.elevation);
            if (bulge == 0.0) {
                points.add(end);
                continue;
            }
            // the middle of the arc is bulge × half the chord to its right
            double[] middle = world(axes, (p[0] + q[0] + bulge * (q[1] - p[1])) / 2,
                    (p[1] + q[1] - bulge * (q[0] - p[0])) / 2, e.elevation);
            double[][] arc = DocumentDrawing.wirePoints(3, new double[][] { points.get(points.size() - 1), middle, end });
            points.addAll(Arrays.asList(arc).subList(1, arc.length));
        }
        lines(points.toArray(new double[0][]));
    }

    private static double[] world(double[][] axes, double x, double y, double z) {
        return sum(sum(scaled(axes[0], x), scaled(axes[1], y)), scaled(axes[2], z));
    }

    private static double[] triple(ByteBuffer b) {
        return new double[] { b.getDouble(), b.getDouble(), b.getDouble() };
    }

    private static double[][] points(ByteBuffer b, int count) {
        if (count < 0 || count > b.remaining() / 24) {
            throw new IllegalArgumentException("number of points");
        }
        double[][] p = new double[count][];
        for (int i = 0; i < count; i++) {
            p[i] = triple(b);
        }
        return p;
    }

    private static double[][] arc(double[] center, double[] x, double[] y, double start, double sweep) {
        if (!(Math.abs(sweep) <= 4 * Math.PI)) {
            throw new IllegalArgumentException("sweep");
        }
        double[][] p = new double[Math.max(2, (int) Math.ceil(Math.abs(sweep) / STEP)) + 1][];
        for (int i = 0; i < p.length; i++) {
            double a = start + sweep * i / (p.length - 1);
            p[i] = sum(center, sum(scaled(x, Math.cos(a)), scaled(y, Math.sin(a))));
        }
        return p;
    }

    private double[][] placed(double[][] points) {
        if (transforms.isEmpty()) {
            return points;
        }
        double[][] p = new double[points.length][];
        for (int i = 0; i < p.length; i++) {
            p[i] = point(transforms.peek(), points[i]);
        }
        return p;
    }

    private static double[] point(double[] m, double[] p) {
        return sum(vector(m, p), new double[] { m[3], m[7], m[11] });
    }

    private static double[] vector(double[] m, double[] p) {
        double[] r = new double[3];
        for (int i = 0; i < 3; i++) {
            r[i] = m[4 * i] * p[0] + m[4 * i + 1] * p[1] + m[4 * i + 2] * p[2];
        }
        return r;
    }

    private static double[] product(double[] a, double[] b) {
        double[] r = new double[16];
        for (int i = 0; i < 4; i++) {
            for (int j = 0; j < 4; j++) {
                for (int k = 0; k < 4; k++) {
                    r[4 * i + j] += a[4 * i + k] * b[4 * k + j];
                }
            }
        }
        return r;
    }

    /** The x, y and z axes of the object coordinate system of a normal (arbitrary axis algorithm). */
    private static double[][] axes(double[] normal) {
        double[] z = unit(normal);
        double[] x = Math.abs(z[0]) < 1.0 / 64.0 && Math.abs(z[1]) < 1.0 / 64.0
                ? new double[] { z[2], 0.0, -z[0] } : new double[] { -z[1], z[0], 0.0 };
        x = unit(x);
        return new double[][] { x, cross(z, x), z };
    }

    private static double length(double[] v) {
        return Math.sqrt(dot(v, v));
    }

    private static double[] unit(double[] v) {
        double length = length(v);
        return length > 0.0 ? scaled(v, 1.0 / length) : new double[] { 0.0, 0.0, 1.0 };
    }

    private static double[] scaled(double[] v, double s) {
        return new double[] { v[0] * s, v[1] * s, v[2] * s };
    }

    private static double[] sum(double[] a, double[] b) {
        return new double[] { a[0] + b[0], a[1] + b[1], a[2] + b[2] };
    }

    private static double[] minus(double[] a, double[] b) {
        return new double[] { a[0] - b[0], a[1] - b[1], a[2] - b[2] };
    }

    private static double[] cross(double[] a, double[] b) {
        return new double[] { a[1] * b[2] - a[2] * b[1], a[2] * b[0] - a[0] * b[2], a[0] * b[1] - a[1] * b[0] };
    }

    private static double dot(double[] a, double[] b) {
        return a[0] * b[0] + a[1] * b[1] + a[2] * b[2];
    }
}
