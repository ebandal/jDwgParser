package io.dwg.acis;

import java.util.ArrayList;
import java.util.List;

/**
 * The edges of an ACIS model as polylines, to draw a REGION, 3DSOLID or BODY.
 *
 * <p>Record fields follow "SAT Save File Format", ACIS 7.0 (Spatial, 2001): an edge points at its
 * start and end vertex, a coedge and its curve, and has a sense; a vertex points at a point; the
 * curves are straight (root, direction), ellipse (centre, normal, major axis, ratio) and
 * intcurve, whose subtype holds a B-spline ("nubs" or "nurbs": degree, closure, knot count,
 * knots with multiplicity, control points). The body points at a transform (3×3 matrix,
 * translation, scale).
 *
 * <p>Settled on the samples (2026-12-10; 2,984 straight and ellipse edges, 92 intcurve edges):
 * <ul>
 * <li>From version 20800 an edge stores the parameter of its start and end vertex after each
 *     vertex pointer. The curve passes the vertices at curve(t) for a forward edge and at
 *     curve(−t) for a reversed one; an intcurve whose own sense is reversed negates t once more.
 *     Older SAT has no parameters: they are found by projecting the vertices on the curve.</li>
 * <li>A vertex from version 21200 has an integer before its point pointer, so the point is the
 *     last pointer.</li>
 * <li>An intcurve subtype from version 21200 starts with an integer (20900 in the samples) and an
 *     enumeration: 0 when the B-spline follows, 1 when only a summary of the curve is stored, in
 *     which case the edge is drawn as a straight line between its vertices.</li>
 * <li>The B-spline knots are given without the first and last knot of the usual clamped knot
 *     vector: the end knots have multiplicity equal to the degree, and there are
 *     knots − degree + 1 control points.</li>
 * <li>Subtype references ({@code ref n}) count the subtype definitions of the whole model in
 *     the order they appear (as the manual's example shows), references not included.</li>
 * </ul>
 * Not checked against a sample: weights of rational B-splines (read as a fourth number after
 * each control point), and how the body transform combines beyond a translation (no SAB sample
 * has one; the one SAT sample with one, 2000/Cone.dwg, a translation, puts the base circle where
 * the stored isolines end).
 */
public final class AcisEdges {

    private static final double STEP = Math.PI / 36;     // 5 degrees per segment of an arc

    private final List<AcisRecord> records;
    private final List<double[][]> polylines = new ArrayList<>();
    private final List<Bspline> subtypes = new ArrayList<>();
    private double[] transform;
    private int chords;

    private AcisEdges(AcisReader.Model model) {
        this.records = model.records;
    }

    /** The edges of the model, in the coordinates of the drawing. */
    public static AcisEdges of(AcisReader.Model model) {
        AcisEdges e = new AcisEdges(model);
        e.read();
        return e;
    }

    public List<double[][]> polylines() {
        return polylines;
    }

    /** Edges drawn as a straight line between their vertices, their curve not being evaluated. */
    public int chords() {
        return chords;
    }

    private void read() {
        for (AcisRecord r : records) {
            for (int i = 0; i < r.data.size(); i++) {
                if (r.data.get(i).kind == AcisToken.Kind.OPEN && !next(r, i + 1).isWord("ref")) {
                    Bspline b = null;
                    try {
                        b = curveSubtype(r.data, i + 1);
                    } catch (RuntimeException ignored) {
                        // a subtype of another kind or layout; refers to no curve
                    }
                    subtypes.add(b);
                }
            }
        }
        for (AcisRecord r : records) {
            if (r.is("body")) {
                List<Integer> p = r.pointers();
                if (p.size() >= 3 && p.get(2) >= 0 && records.get(p.get(2)).is("transform")) {
                    double[] t = records.get(p.get(2)).numbers();
                    if (t.length >= 13 && !identity(t)) {
                        transform = t;
                    }
                }
                break;
            }
        }
        for (AcisRecord r : records) {
            if (r.is("edge") && !r.is("coedge")) {
                double[][] line = edge(r);
                if (line != null) {
                    polylines.add(line);
                }
            }
        }
    }

    private static AcisToken next(AcisRecord r, int i) {
        return i < r.data.size() ? r.data.get(i) : AcisToken.CLOSE;
    }

    private static boolean identity(double[] t) {
        double[] id = { 1, 0, 0, 0, 1, 0, 0, 0, 1, 0, 0, 0, 1 };
        for (int i = 0; i < id.length; i++) {
            if (t[i] != id[i]) {
                return false;
            }
        }
        return true;
    }

    // ---------------------------------------------------------------- edges

    private double[][] edge(AcisRecord r) {
        List<Integer> p = r.pointers();
        if (p.size() < 4 || p.get(0) < 0 || p.get(1) < 0) {
            return null;
        }
        double[] a = vertex(p.get(0));
        double[] b = vertex(p.get(1));
        boolean closed = p.get(0).intValue() == p.get(1).intValue();
        int curve = p.get(3);
        boolean reversed = false;
        List<Double> params = new ArrayList<>();
        int pointers = 0;
        for (AcisToken t : r.data) {
            if (t.kind == AcisToken.Kind.POINTER) {
                pointers++;
            } else if (pointers <= 2 && t.kind == AcisToken.Kind.DOUBLE) {
                params.add(t.number());
            } else if (pointers == 4 && t.kind != AcisToken.Kind.DOUBLE) {
                reversed = t.isReversed();
                break;
            }
        }
        double sign = reversed ? -1 : 1;
        Curve c = curve < 0 ? null : curve(records.get(curve));
        double[][] line;
        if (c == null) {
            if (closed) {
                return null;                    // a point, such as the apex of a cone
            }
            chords += curve >= 0 ? 1 : 0;
            line = new double[][] { a, b };
        } else if (params.size() == 2) {
            line = c.sample(sign * params.get(0), sign * params.get(1));
        } else {
            double t0 = c.param(a);
            double t1 = closed ? t0 + sign * c.period() : c.param(b);
            if (c.period() > 0 && !closed) {
                while (sign * (t1 - t0) <= 0) {
                    t1 += sign * c.period();
                }
            }
            line = c.sample(t0, t1);
        }
        if (transform != null) {
            for (int i = 0; i < line.length; i++) {
                line[i] = transformed(line[i], transform);
            }
        }
        return line;
    }

    private double[] vertex(int index) {
        List<Integer> p = records.get(index).pointers();
        return records.get(p.get(p.size() - 1)).numbers();
    }

    /** Through an ACIS transform: translation + scale × (x·row1 + y·row2 + z·row3). */
    static double[] transformed(double[] p, double[] t) {
        double scale = t[12] == 0 ? 1 : t[12];
        double[] r = new double[3];
        for (int k = 0; k < 3; k++) {
            r[k] = t[9 + k] + scale * (p[0] * t[k] + p[1] * t[3 + k] + p[2] * t[6 + k]);
        }
        return r;
    }

    // ---------------------------------------------------------------- curves

    private abstract static class Curve {
        abstract double[] at(double t);

        /** The parameter of a point on the curve. */
        abstract double param(double[] p);

        /** The period, 0 for an open curve. */
        double period() {
            return 0;
        }

        int segments(double t0, double t1) {
            return 1;
        }

        double[][] sample(double t0, double t1) {
            int n = Math.max(1, segments(t0, t1));
            double[][] r = new double[n + 1][];
            for (int i = 0; i <= n; i++) {
                r[i] = at(t0 + (t1 - t0) * i / n);
            }
            return r;
        }
    }

    private Curve curve(AcisRecord r) {
        double[] v = r.numbers();
        if (r.is("straight-curve") && v.length >= 6) {
            return new Curve() {
                @Override
                double[] at(double t) {
                    return new double[] { v[0] + t * v[3], v[1] + t * v[4], v[2] + t * v[5] };
                }

                @Override
                double param(double[] p) {
                    double d = v[3] * v[3] + v[4] * v[4] + v[5] * v[5];
                    return ((p[0] - v[0]) * v[3] + (p[1] - v[1]) * v[4] + (p[2] - v[2]) * v[5]) / d;
                }
            };
        }
        if (r.is("ellipse-curve") && v.length >= 10) {
            double[] c = { v[0], v[1], v[2] };
            double[] major = { v[6], v[7], v[8] };
            double[] n = { v[3], v[4], v[5] };
            double[] minor = cross(n, major);
            for (int k = 0; k < 3; k++) {
                minor[k] *= v[9];
            }
            return new Curve() {
                @Override
                double[] at(double t) {
                    double cos = Math.cos(t);
                    double sin = Math.sin(t);
                    return new double[] { c[0] + cos * major[0] + sin * minor[0],
                            c[1] + cos * major[1] + sin * minor[1], c[2] + cos * major[2] + sin * minor[2] };
                }

                @Override
                double param(double[] p) {
                    double[] d = { p[0] - c[0], p[1] - c[1], p[2] - c[2] };
                    return Math.atan2(dot(d, minor) / dot(minor, minor), dot(d, major) / dot(major, major));
                }

                @Override
                double period() {
                    return 2 * Math.PI;
                }

                @Override
                int segments(double t0, double t1) {
                    return (int) Math.ceil(Math.abs(t1 - t0) / STEP);
                }
            };
        }
        if (r.is("intcurve-curve")) {
            int open = -1;
            for (int i = 0; i < r.data.size(); i++) {
                if (r.data.get(i).kind == AcisToken.Kind.OPEN) {
                    open = i;
                    break;
                }
            }
            if (open < 1) {
                return null;
            }
            Bspline b;
            if (next(r, open + 1).isWord("ref")) {
                int k = (int) r.data.get(open + 2).number();
                b = k >= 0 && k < subtypes.size() ? subtypes.get(k) : null;
            } else {
                b = curveSubtype(r.data, open + 1);
            }
            if (b == null) {
                return null;
            }
            double own = r.data.get(open - 1).isReversed() ? -1 : 1;
            return new Curve() {
                @Override
                double[] at(double t) {
                    return b.at(own * t);
                }

                @Override
                double param(double[] p) {
                    return own * b.param(p);
                }

                @Override
                int segments(double t0, double t1) {
                    return b.segments(own * t0, own * t1);
                }
            };
        }
        return null;
    }

    /** The B-spline of a curve subtype whose name is at {@code i}, or null if none is stored. */
    private static Bspline curveSubtype(List<AcisToken> d, int i) {
        AcisToken name = d.get(i++);
        if (name.kind != AcisToken.Kind.WORD || !name.text().endsWith("cur") || name.text().endsWith("_par_cur")) {
            return null;
        }
        if (d.get(i).kind == AcisToken.Kind.INT) {
            i++;                                // version of the curve data
        }
        if (d.get(i).kind == AcisToken.Kind.ENUM) {
            if (d.get(i).number() != 0) {
                return null;                    // summary only
            }
            i++;
        }
        AcisToken form = d.get(i);
        if (!form.isWord("nubs") && !form.isWord("nurbs")) {
            return null;
        }
        return Bspline.read(d, i);
    }

    // ---------------------------------------------------------------- B-splines

    static final class Bspline {
        final int degree;
        final double[] knots;           // clamped: end knots repeated degree + 1 times
        final double[][] control;
        final double[] weights;         // null if not rational

        Bspline(int degree, double[] knots, double[][] control, double[] weights) {
            this.degree = degree;
            this.knots = knots;
            this.control = control;
            this.weights = weights;
        }

        static Bspline read(List<AcisToken> d, int i) {
            boolean rational = d.get(i++).isWord("nurbs");
            int degree = (int) d.get(i++).number();
            i++;                                // closure
            int count = (int) d.get(i++).number();
            List<Double> knots = new ArrayList<>();
            for (int k = 0; k < count; k++) {
                double value = d.get(i++).number();
                int multiplicity = (int) d.get(i++).number();
                for (int m = 0; m < multiplicity; m++) {
                    knots.add(value);
                }
            }
            if (knots.isEmpty()) {
                throw new IllegalArgumentException("B-spline without knots");
            }
            int n = knots.size() - degree + 1;
            double[] u = new double[knots.size() + 2];
            u[0] = knots.get(0);
            for (int k = 0; k < knots.size(); k++) {
                u[k + 1] = knots.get(k);
            }
            u[u.length - 1] = knots.get(knots.size() - 1);
            double[][] control = new double[n][];
            double[] weights = rational ? new double[n] : null;
            for (int k = 0; k < n; k++) {
                AcisToken t = d.get(i);
                if (t.kind == AcisToken.Kind.TRIPLE) {
                    control[k] = t.triple();
                    i++;
                } else {
                    control[k] = new double[] { d.get(i).number(), d.get(i + 1).number(), d.get(i + 2).number() };
                    for (int c = 0; c < 3; c++) {
                        if (!d.get(i + c).isNumber()) {
                            throw new IllegalArgumentException("control point is not a number");
                        }
                    }
                    i += 3;
                }
                if (rational) {
                    weights[k] = d.get(i++).number();
                }
            }
            return new Bspline(degree, u, control, weights);
        }

        double low() {
            return knots[degree];
        }

        double high() {
            return knots[knots.length - degree - 1];
        }

        /** de Boor's algorithm. */
        double[] at(double t) {
            int p = degree;
            t = Math.min(Math.max(t, low()), high());
            int s = p;
            while (s < knots.length - p - 2 && t >= knots[s + 1]) {
                s++;
            }
            double[][] d = new double[p + 1][];
            for (int j = 0; j <= p; j++) {
                double[] c = control[j + s - p];
                double w = weights == null ? 1 : weights[j + s - p];
                d[j] = new double[] { c[0] * w, c[1] * w, c[2] * w, w };
            }
            for (int r = 1; r <= p; r++) {
                for (int j = p; j >= r; j--) {
                    double den = knots[j + 1 + s - r] - knots[j + s - p];
                    double a = den == 0 ? 0 : (t - knots[j + s - p]) / den;
                    for (int c = 0; c < 4; c++) {
                        d[j][c] = (1 - a) * d[j - 1][c] + a * d[j][c];
                    }
                }
            }
            return new double[] { d[p][0] / d[p][3], d[p][1] / d[p][3], d[p][2] / d[p][3] };
        }

        /** The parameter of the nearest of a few hundred points along the curve. */
        double param(double[] p) {
            int n = 400;
            double best = low();
            double bestDistance = Double.MAX_VALUE;
            for (int i = 0; i <= n; i++) {
                double t = low() + (high() - low()) * i / n;
                double[] q = at(t);
                double dd = (q[0] - p[0]) * (q[0] - p[0]) + (q[1] - p[1]) * (q[1] - p[1]) + (q[2] - p[2]) * (q[2] - p[2]);
                if (dd < bestDistance) {
                    bestDistance = dd;
                    best = t;
                }
            }
            return best;
        }

        /** Four segments per knot span crossed. */
        int segments(double t0, double t1) {
            double lo = Math.min(t0, t1);
            double hi = Math.max(t0, t1);
            int spans = 1;
            for (int k = degree + 1; k < knots.length - degree - 1; k++) {
                if (knots[k] > lo && knots[k] < hi && knots[k] != knots[k - 1]) {
                    spans++;
                }
            }
            return 4 * spans;
        }
    }

    // ---------------------------------------------------------------- vectors

    private static double[] cross(double[] a, double[] b) {
        return new double[] { a[1] * b[2] - a[2] * b[1], a[2] * b[0] - a[0] * b[2], a[0] * b[1] - a[1] * b[0] };
    }

    private static double dot(double[] a, double[] b) {
        return a[0] * b[0] + a[1] * b[1] + a[2] * b[2];
    }
}
