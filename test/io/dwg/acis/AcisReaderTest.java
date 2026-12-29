package io.dwg.acis;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.List;

import org.junit.jupiter.api.Test;

/** ACIS records and edges from small hand-written models. */
class AcisReaderTest {

    /** A body of one straight edge, in SAT 7.0 form: three header lines, entity IDs, sequence numbers. */
    private static final String SAT_700 = "700 0 1 0\n"
            + "@4 test @8 ACIS 7.0 @24 Thu Dec 10 00:00:00 2026\n"
            + "1 9.9999999999999995e-007 1e-010\n"
            + "-0 body $-1 -1 $-1 $1 $-1 #\n"
            + "-1 edge $-1 -1 $2 $3 $-1 $4 reversed #\n"
            + "-2 vertex $-1 -1 $1 $5 #\n"
            + "-3 vertex $-1 -1 $1 $6 #\n"
            + "-4 straight-curve $-1 -1 0 0 0 1 0 0 I I #\n"
            + "-5 point $-1 -1 -2 0 0 #\n"
            + "-6 point $-1 -1 3 0 0 #\n"
            + "End-of-ACIS-data\n";

    @Test
    void satRecordsLeaveOutTheEntityFields() {
        AcisReader.Model m = AcisReader.sat(SAT_700);
        assertEquals(700, m.version);
        assertEquals(7, m.records.size());
        assertEquals("edge $2 $3 $-1 $4 reversed #", m.records.get(1).toString());
        assertEquals("straight-curve", m.records.get(4).name);
        assertArrayEquals(new double[] { -2, 0, 0 }, m.records.get(5).numbers());
    }

    /** Without stored parameters, the vertices are projected on the curve. */
    @Test
    void edgeRunsFromVertexToVertex() {
        List<double[][]> lines = AcisEdges.of(AcisReader.sat(SAT_700)).polylines();
        assertEquals(1, lines.size());
        assertArrayEquals(new double[] { -2, 0, 0 }, lines.get(0)[0], 1e-12);
        assertArrayEquals(new double[] { 3, 0, 0 }, lines.get(0)[1], 1e-12);
    }

    /**
     * The same edge in SAB as from version 20800: three fields before the class data, the vertex
     * parameters stored, the reversed edge passing its vertices at curve(−t), a full ellipse.
     */
    @Test
    void sabEdgesWithParameters() {
        Sab s = new Sab(21800);
        s.record("body", p(-1), i(-1), p(-1), p(1), p(-1), p(-1));
        s.record("edge", p(-1), i(-1), p(-1), p(2), d(-3), p(3), d(2), p(-1), p(4), logical(true), str("unknown"));
        s.record("vertex", p(-1), i(-1), p(-1), p(1), i(1), p(5));
        s.record("vertex", p(-1), i(-1), p(-1), p(1), i(1), p(6));
        s.record("straight-curve", p(-1), i(-1), p(-1), position(0, 0, 0), position(1, 0, 0), logical(false), logical(false));
        s.record("point", p(-1), i(-1), p(-1), position(3, 0, 0));
        s.record("point", p(-1), i(-1), p(-1), position(-2, 0, 0));
        s.record("edge", p(-1), i(-1), p(-1), p(8), d(0), p(8), d(2 * Math.PI), p(-1), p(9), logical(false), str("unknown"));
        s.record("vertex", p(-1), i(-1), p(-1), p(7), i(1), p(10));
        s.record("ellipse-curve", p(-1), i(-1), p(-1), position(0, 0, 1), position(0, 0, 1), position(2, 0, 0), d(0.5),
                logical(false), logical(false));
        s.record("point", p(-1), i(-1), p(-1), position(2, 0, 1));
        AcisReader.Model m = AcisReader.sab(s.bytes());
        assertEquals(21800, m.version);
        List<double[][]> lines = AcisEdges.of(m).polylines();
        assertEquals(2, lines.size());
        assertArrayEquals(new double[] { 3, 0, 0 }, lines.get(0)[0], 1e-12);
        assertArrayEquals(new double[] { -2, 0, 0 }, lines.get(0)[1], 1e-12);
        double[][] ellipse = lines.get(1);
        assertEquals(73, ellipse.length, "72 segments of 5 degrees");
        assertArrayEquals(new double[] { 2, 0, 1 }, ellipse[0], 1e-12);
        assertArrayEquals(new double[] { 0, 1, 1 }, ellipse[18], 1e-12);   // minor axis: normal × major × ratio
        assertArrayEquals(ellipse[0], ellipse[72], 1e-12);
    }

    /** A transform has two fields before its rows, the other records of a SAB model three. */
    @Test
    void sabTransformKeepsItsFirstRow() {
        Sab s = new Sab(21800);
        s.record("body", p(-1), i(-1), p(-1), p(-1), p(-1), p(1));
        s.record("transform", p(-1), i(-1), position(0, 1, 0), position(-1, 0, 0), position(0, 0, 1),
                position(10, 20, 30), d(2), logical(true), logical(false), logical(false));
        s.record("edge", p(-1), i(-1), p(-1), p(3), d(0), p(4), d(2), p(-1), p(5), logical(false), str("unknown"));
        s.record("vertex", p(-1), i(-1), p(-1), p(2), i(1), p(6));
        s.record("vertex", p(-1), i(-1), p(-1), p(2), i(1), p(7));
        s.record("straight-curve", p(-1), i(-1), p(-1), position(0, 0, 0), position(1, 0, 0), logical(false), logical(false));
        s.record("point", p(-1), i(-1), p(-1), position(0, 0, 0));
        s.record("point", p(-1), i(-1), p(-1), position(2, 0, 0));
        double[][] line = AcisEdges.of(AcisReader.sab(s.bytes())).polylines().get(0);
        assertArrayEquals(new double[] { 10, 20, 30 }, line[0], 1e-12);
        assertArrayEquals(new double[] { 10, 24, 30 }, line[1], 1e-12);
    }

    /** A cubic B-spline curve with clamped ends passes its first and last control points. */
    @Test
    void bsplineCurve() {
        Sab s = new Sab(21800);
        s.record("body", p(-1), i(-1), p(-1), p(-1), p(-1), p(-1));
        s.record("edge", p(-1), i(-1), p(-1), p(2), d(0), p(3), d(1), p(-1), p(4), logical(false), str("unknown"));
        s.record("vertex", p(-1), i(-1), p(-1), p(1), i(1), p(5));
        s.record("vertex", p(-1), i(-1), p(-1), p(1), i(1), p(6));
        s.record("intcurve-curve", p(-1), i(-1), p(-1), logical(false), AcisToken.OPEN, word("exact_int_cur"), i(20900),
                e(0), word("nubs"), i(3), e(0), i(2), d(0), i(3), d(1), i(3), d(0), d(0), d(0), d(1), d(2), d(0), d(2),
                d(2), d(0), d(3), d(0), d(0), AcisToken.CLOSE);
        s.record("point", p(-1), i(-1), p(-1), position(0, 0, 0));
        s.record("point", p(-1), i(-1), p(-1), position(3, 0, 0));
        List<double[][]> lines = AcisEdges.of(AcisReader.sab(s.bytes())).polylines();
        assertEquals(1, lines.size());
        double[][] l = lines.get(0);
        assertArrayEquals(new double[] { 0, 0, 0 }, l[0], 1e-12);
        assertArrayEquals(new double[] { 3, 0, 0 }, l[l.length - 1], 1e-12);
        assertEquals(1.5, l[l.length / 2][1], 1e-12, "Bezier midpoint: (0 + 3·2 + 3·2 + 0) / 8");
    }

    @Test
    void unknownSabTagIsRefused() {
        Sab s = new Sab(21800);
        s.out.write(0x42);
        assertThrows(AcisReader.FormatException.class, () -> AcisReader.sab(s.bytes()));
        assertThrows(AcisReader.FormatException.class, () -> AcisReader.sab("not a model".getBytes(StandardCharsets.US_ASCII)));
    }

    // ---------------------------------------------------------------- writing SAB

    private interface Field {
        void write(ByteArrayOutputStream o);
    }

    private static final class Sab {
        final ByteArrayOutputStream out = new ByteArrayOutputStream();

        Sab(int version) {
            out.write("ACIS BinaryFile".getBytes(StandardCharsets.US_ASCII), 0, 15);
            for (int v : new int[] { version, 0, 1, 0 }) {
                ints(out, 0, v);
            }
            str("test").write(out);
            d(1).write(out);
        }

        void record(String name, Object... fields) {
            String[] parts = name.split("-");
            for (int k = 0; k < parts.length; k++) {
                text(out, k < parts.length - 1 ? 0x0e : 0x0d, parts[k]);
            }
            for (Object f : fields) {
                if (f == AcisToken.OPEN) {
                    out.write(0x0f);
                } else if (f == AcisToken.CLOSE) {
                    out.write(0x10);
                } else {
                    ((Field) f).write(out);
                }
            }
            out.write(0x11);
        }

        byte[] bytes() {
            return out.toByteArray();
        }
    }

    private static void ints(ByteArrayOutputStream o, int tag, int v) {
        if (tag != 0) {
            o.write(tag);
        }
        byte[] b = ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(v).array();
        o.write(b, 0, 4);
    }

    private static void text(ByteArrayOutputStream o, int tag, String s) {
        o.write(tag);
        o.write(s.length());
        o.write(s.getBytes(StandardCharsets.US_ASCII), 0, s.length());
    }

    private static Field p(int v) { return o -> ints(o, 0x0c, v); }
    private static Field i(int v) { return o -> ints(o, 0x04, v); }
    private static Field e(int v) { return o -> ints(o, 0x15, v); }
    private static Field logical(boolean v) { return o -> o.write(v ? 0x0a : 0x0b); }
    private static Field str(String s) { return o -> text(o, 0x07, s); }
    private static Field word(String s) { return o -> text(o, 0x0d, s); }

    private static Field d(double v) {
        return o -> {
            o.write(0x06);
            o.write(ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN).putDouble(v).array(), 0, 8);
        };
    }

    private static Field position(double x, double y, double z) {
        return o -> {
            o.write(0x13);
            o.write(ByteBuffer.allocate(24).order(ByteOrder.LITTLE_ENDIAN).putDouble(x).putDouble(y).putDouble(z).array(), 0, 24);
        };
    }
}
