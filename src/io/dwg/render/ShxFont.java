package io.dwg.render;

import java.awt.geom.AffineTransform;
import java.awt.geom.Path2D;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * A compiled shape file (.shx): the strokes of the characters of a font, or of shapes.
 * <p>What the codes of a shape do is published: Autodesk, AutoCAD Customization Guide, "Shape
 * Descriptions" (vectors and the special codes 0-14), "Text Font Descriptions" and "Extended Big
 * Font Files". The compiled file is not; its layout was found by comparing shape sources with
 * their compiled files, and reads 68 files of the three kinds to their last byte, with every
 * character ending at the end of its data:
 * <pre>
 *   "AutoCAD-86 shapes 1.0" CR LF 1A    first, last, count (16 bits, low byte first),
 *                                       count x (number, length), then the shapes in that order
 *   "AutoCAD-86 unifont 1.0" CR LF 1A   count, count x (number, length, shape)
 *   "AutoCAD-86 bigfont 1.0" CR LF 1A   8, entries, ranges, ranges x (first, last lead byte),
 *                                       entries x (number, length, 32 bit position); unused ones are 0
 * </pre>
 * A shape is its name, a 0 byte and its codes. Shape 0 describes the font: above, below, modes.
 */
final class ShxFont {

    /** The strokes of a character in font units, y up from the baseline start, and where the next one starts. */
    static final class Glyph {
        final Path2D.Double path = new Path2D.Double();
        double advance;
    }

    private static final int MAX_DEPTH = 8;
    /** Codes run for one character, those of its subshapes included: a damaged font can call itself many times. */
    private static final int MAX_CODES = 100_000;

    private final byte[] data;
    private final boolean unicode;
    private final boolean big;
    /** number -> {position, length} of the codes */
    private final Map<Integer, int[]> shapes = new HashMap<>();
    private final Map<Integer, Glyph> glyphs = new HashMap<>();
    private double height;
    private double below;
    private double cellWidth;               // extended big fonts: the size of a primitive
    private double cellHeight;

    private ShxFont(byte[] data) throws IOException {
        this.data = data;
        int end = 0;
        while (end < data.length && end < 40 && data[end] != 0x1A) end++;
        String kind = new String(data, 0, Math.min(end, data.length), java.nio.charset.StandardCharsets.ISO_8859_1);
        if (end >= data.length || data[end] != 0x1A || !kind.startsWith("AutoCAD-86 ")) {
            throw new IOException("not a compiled shape file");
        }
        unicode = kind.contains("unifont");
        big = kind.contains("bigfont");
        int p = end + 1;
        if (unicode) {
            int count = u16(p);
            p += 2;
            for (int i = 0; i < count; i++) {
                int length = u16(p + 2);
                add(u16(p), p + 4, length);
                p += 4 + length;
            }
        } else if (big) {
            int count = u16(p + 2);
            p += 6 + 4 * u16(p + 4);
            for (int i = 0; i < count; i++, p += 8) {
                if (u16(p + 2) != 0) {
                    add(u16(p), u16(p + 4) | u16(p + 6) << 16, u16(p + 2));
                }
            }
        } else if (kind.contains("shapes")) {
            int count = u16(p + 4);
            int at = p + 6 + 4 * count;
            for (int i = 0; i < count; i++) {
                int length = u16(p + 8 + 4 * i);
                add(u16(p + 6 + 4 * i), at, length);
                at += length;
            }
        } else {
            throw new IOException("unknown kind of shape file");
        }
        int[] head = shapes.get(0);
        if (head != null && head[1] >= 2) {
            height = u8(head[0]);
            below = u8(head[0] + 1);
            if (height == 0.0 && below > 0.0) {
                height = usualHeight();                     // one big font is so; its below says nothing either
                below = 0.0;
            }
            if (big && head[1] >= 4) {
                cellHeight = u8(head[0]);
                cellWidth = u8(head[0] + 3);
            }
        }
    }

    static ShxFont read(byte[] data) throws IOException {
        return new ShxFont(data);
    }

    private void add(int number, int position, int length) throws IOException {
        if (position < 0 || position + length > data.length) {
            throw new IOException("a shape is outside of the file");
        }
        int codes = position;
        while (codes < position + length && data[codes] != 0) codes++;      // the name
        codes = Math.min(codes + 1, position + length);
        shapes.put(number, new int[] { codes, position + length - codes });
    }

    /** A text font rather than a file of shapes. */
    boolean isFont() {
        return height > 0.0;
    }

    /** Its characters are numbered as in a double byte character set. */
    boolean isBig() {
        return big;
    }

    boolean isUnicode() {
        return unicode;
    }

    /** The height of a capital letter in font units. */
    double height() {
        return height;
    }

    /** How far letters reach below the baseline, in font units. */
    double below() {
        return below;
    }

    /** The height the characters are drawn for: that of the taller ones (nine in ten are not higher), in whole units. */
    private double usualHeight() {
        List<Integer> numbers = new ArrayList<>(shapes.keySet());
        java.util.Collections.sort(numbers);
        List<Double> tops = new ArrayList<>();
        int step = Math.max(1, numbers.size() / 200);
        for (int i = 0; i < numbers.size(); i += step) {
            Glyph g = numbers.get(i) < 256 ? null : glyph(numbers.get(i));
            if (g != null && g.path.getCurrentPoint() != null) {
                tops.add(g.path.getBounds2D().getMaxY());
            }
        }
        java.util.Collections.sort(tops);
        return tops.isEmpty() ? 0.0 : Math.max(1.0, Math.rint(tops.get(tops.size() * 9 / 10)));
    }

    boolean has(int number) {
        return number != 0 && shapes.containsKey(number);
    }

    /** The strokes of a character or shape, or null if the file does not have it. */
    synchronized Glyph glyph(int number) {
        if (!has(number)) {
            return null;
        }
        Glyph g = glyphs.get(number);
        if (g == null) {
            g = new Glyph();
            Pen pen = new Pen(g.path);
            run(shapes.get(number), pen, 0);
            g.advance = pen.x;
            glyphs.put(number, g);
        }
        return g;
    }

    /** Where the drawing of a shape stands. */
    private static final class Pen {
        final Path2D.Double path;
        double x;
        double y;
        double scale = 1.0;
        boolean down = true;
        boolean started;                                    // the path is at (x, y)
        final java.util.ArrayDeque<double[]> stack = new java.util.ArrayDeque<>();
        int codes;

        Pen(Path2D.Double path) {
            this.path = path;
        }

        void move(double dx, double dy) {
            begin();
            x += dx;
            y += dy;
            if (down) {
                path.lineTo(x, y);
            } else {
                started = false;
            }
        }

        private void begin() {
            if (down && !started) {
                path.moveTo(x, y);
                started = true;
            }
        }

        /** An arc from the present position; the angles in radians, counterclockwise. */
        void arc(double radius, double from, double sweep) {
            begin();
            double cx = x - radius * Math.cos(from), cy = y - radius * Math.sin(from);
            int parts = Math.max(1, (int) Math.ceil(Math.abs(sweep) / (Math.PI / 4) - 1e-9));
            double step = sweep / parts, k = 4.0 / 3.0 * Math.tan(step / 4);
            for (int i = 0; i < parts; i++) {
                double a = from + i * step, b = a + step;
                double ex = cx + radius * Math.cos(b), ey = cy + radius * Math.sin(b);
                if (down) {
                    path.curveTo(x - k * radius * Math.sin(a), y + k * radius * Math.cos(a),
                            ex + k * radius * Math.sin(b), ey - k * radius * Math.cos(b), ex, ey);
                }
                x = ex;
                y = ey;
            }
            started &= down;
        }

        /** An arc given by its chord and bulge: 127 is a half circle, counterclockwise when positive. */
        void bulge(double dx, double dy, int bulge) {
            double chord = Math.hypot(dx, dy);
            if (bulge == 0 || chord == 0.0) {
                move(dx, dy);
                return;
            }
            double ex = x + dx, ey = y + dy;
            double sweep = 4 * Math.atan(bulge / 127.0);
            double radius = chord / 2 / Math.sin(Math.abs(sweep) / 2);
            double start = Math.atan2(dy, dx) - sweep / 2 - Math.signum(sweep) * Math.PI / 2;
            arc(radius, start, sweep);
            x = ex;                                         // without the rounding of the angles
            y = ey;
        }
    }

    /** The 16 directions of a vector: its longer component is its length. */
    private static final double[] DIRECTION_X = { 1, 1, 1, 0.5, 0, -0.5, -1, -1, -1, -1, -1, -0.5, 0, 0.5, 1, 1 };
    private static final double[] DIRECTION_Y = { 0, 0.5, 1, 1, 1, 1, 1, 0.5, 0, -0.5, -1, -1, -1, -1, -1, -0.5 };

    private void run(int[] shape, Pen pen, int depth) {
        int p = shape[0], end = shape[0] + shape[1];
        boolean skip = false;                               // the command after code 14 is for vertical text only
        while (p < end && ++pen.codes <= MAX_CODES) {
            int code = u8(p++);
            boolean run = !skip;
            skip = false;
            if (code > 15 || code == 15) {
                double length = (code >> 4) * pen.scale;
                if (run) {
                    pen.move(length * DIRECTION_X[code & 15], length * DIRECTION_Y[code & 15]);
                }
                continue;
            }
            switch (code) {
                case 0:
                    return;
                case 1:
                case 2:
                    if (run) {
                        pen.down = code == 1;
                        pen.started &= pen.down;
                    }
                    break;
                case 3:
                    if (run && u8(p) != 0) pen.scale /= u8(p);
                    p++;
                    break;
                case 4:
                    if (run && u8(p) != 0) pen.scale *= u8(p);
                    p++;
                    break;
                case 5:
                    if (run && pen.stack.size() < 64) pen.stack.push(new double[] { pen.x, pen.y });
                    break;
                case 6:
                    if (run && !pen.stack.isEmpty()) {
                        double[] at = pen.stack.pop();
                        pen.x = at[0];
                        pen.y = at[1];
                        pen.started = false;
                    }
                    break;
                case 7:
                    if (big && u8(p) == 0) {
                        if (run) primitive(p + 1, pen, depth);
                        p += 7;
                    } else {
                        int number = unicode ? u8(p) << 8 | u8(p + 1) : u8(p);
                        p += unicode ? 2 : 1;
                        if (run && depth < MAX_DEPTH && has(number)) {
                            run(shapes.get(number), pen, depth + 1);
                        }
                    }
                    break;
                case 8:
                    if (run) pen.move(s8(p) * pen.scale, s8(p + 1) * pen.scale);
                    p += 2;
                    break;
                case 9:
                    for (; p + 1 < end && (s8(p) != 0 || s8(p + 1) != 0); p += 2) {
                        if (run) pen.move(s8(p) * pen.scale, s8(p + 1) * pen.scale);
                    }
                    p += 2;
                    break;
                case 10:
                    if (run) octants(u8(p) * pen.scale, 0, 0, u8(p + 1), pen);
                    p += 2;
                    break;
                case 11:
                    if (run) octants((u8(p + 2) * 256 + u8(p + 3)) * pen.scale, u8(p), u8(p + 1), u8(p + 4), pen);
                    p += 5;
                    break;
                case 12:
                    if (run) pen.bulge(s8(p) * pen.scale, s8(p + 1) * pen.scale, s8(p + 2));
                    p += 3;
                    break;
                case 13:
                    for (; p + 1 < end && (s8(p) != 0 || s8(p + 1) != 0); p += 3) {
                        if (run) pen.bulge(s8(p) * pen.scale, s8(p + 1) * pen.scale, s8(p + 2));
                    }
                    p += 2;
                    break;
                default:                                    // 14
                    skip = true;
                    break;
            }
        }
    }

    /**
     * An arc of whole octants, or with offsets in 1/256 of an octant from where the first and the
     * last one start (an end offset of 0 is the end of the last one).
     */
    private static void octants(double radius, int startOffset, int endOffset, int spec, Pen pen) {
        // bit 7: clockwise; then the first octant S and their count C (-044 of a source is C4 when compiled)
        int sign = (spec & 0x80) != 0 ? -1 : 1;
        int first = spec >> 4 & 7, count = spec & 7;
        if (count == 0) {
            count = 8;
        }
        double octant = Math.PI / 4;
        double from = first * octant + sign * startOffset / 256.0 * octant;
        double sweep = count - startOffset / 256.0 - (endOffset == 0 ? 0.0 : 1.0 - endOffset / 256.0);
        pen.arc(radius, from, sign * sweep * octant);
    }

    /**
     * A primitive of an extended big font: its number, where it starts and the width and height
     * it is scaled to. The position does not move.
     */
    private void primitive(int p, Pen pen, int depth) {
        int number = u8(p) << 8 | u8(p + 1);
        if (depth >= MAX_DEPTH || !has(number) || !(cellWidth > 0.0) || !(cellHeight > 0.0)) {
            return;
        }
        Path2D.Double part = new Path2D.Double();
        Pen inner = new Pen(part);
        inner.codes = pen.codes;
        run(shapes.get(number), inner, depth + 1);
        pen.codes = inner.codes;
        AffineTransform t = new AffineTransform();
        t.translate(pen.x + s8(p + 2) * pen.scale, pen.y + s8(p + 3) * pen.scale);
        t.scale(u8(p + 4) * pen.scale / cellWidth, u8(p + 5) * pen.scale / cellHeight);
        pen.path.append(part.getPathIterator(t), false);
        pen.started = false;
    }

    private int u8(int p) {
        return p < data.length ? data[p] & 0xFF : 0;
    }

    private int s8(int p) {
        return p < data.length ? data[p] : 0;
    }

    private int u16(int p) {
        return u8(p) | u8(p + 1) << 8;
    }
}
