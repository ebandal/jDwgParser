package io.dwg.render;

import java.util.ArrayList;
import java.util.List;

/** Curves flattened to points { x, y }, or { x, y, z } where the points of the curve have a Z. */
final class Curves {
    static final int SEGMENTS_PER_CIRCLE = 96;
    private static final int SEGMENTS_PER_SPAN = 12;
    /** fit points can be far apart, with sharp turns between them */
    private static final int SEGMENTS_OF_FIT = 48;

    private Curves() {
    }

    /** Circular arc from angle start over sweep (radians, positive = counter-clockwise). */
    static List<double[]> arc(double cx, double cy, double r, double start, double sweep) {
        return ellipse(cx, cy, r, 0.0, 0.0, r, start, sweep);
    }

    /** point(t) = center + major * cos(t) + minor * sin(t), for t from start over sweep. */
    static List<double[]> ellipse(double cx, double cy, double majorX, double majorY,
                                  double minorX, double minorY, double start, double sweep) {
        return ellipse(cx, cy, majorX, majorY, minorX, minorY, start, sweep, SEGMENTS_PER_CIRCLE);
    }

    /** @param perCircle the pieces of a full circle */
    static List<double[]> ellipse(double cx, double cy, double majorX, double majorY,
                                  double minorX, double minorY, double start, double sweep, double perCircle) {
        int n = Math.max(2, (int) Math.ceil(Math.abs(sweep) / (2.0 * Math.PI) * perCircle - 1e-9));
        List<double[]> points = new ArrayList<>(n + 1);
        for (int i = 0; i <= n; i++) {
            double t = start + sweep * i / n;
            double c = Math.cos(t);
            double s = Math.sin(t);
            points.add(new double[] { cx + majorX * c + minorX * s, cy + majorY * c + minorY * s });
        }
        return points;
    }

    /** Angle from a to b going counter-clockwise, in (0, 2 pi]. */
    static double ccwSweep(double a, double b) {
        double s = (b - a) % (2.0 * Math.PI);
        if (s <= 1e-12) {
            s += 2.0 * Math.PI;
        }
        return s;
    }

    /** Polyline segment a -> b with bulge = tan(included angle / 4), positive = counter-clockwise. Excludes a. */
    static List<double[]> bulge(double ax, double ay, double bx, double by, double bulge) {
        return bulge(ax, ay, bx, by, bulge, SEGMENTS_PER_CIRCLE);
    }

    static List<double[]> bulge(double ax, double ay, double bx, double by, double bulge, double perCircle) {
        double dx = bx - ax;
        double dy = by - ay;
        double chord = Math.hypot(dx, dy);
        double sweep = 4.0 * Math.atan(bulge);
        double h = chord / 2.0 / Math.tan(sweep / 2.0);     // signed distance chord midpoint -> center
        double cx = (ax + bx) / 2.0 - dy / chord * h;
        double cy = (ay + by) / 2.0 + dx / chord * h;
        double r = Math.hypot(ax - cx, ay - cy);
        List<double[]> points = ellipse(cx, cy, r, 0.0, 0.0, r, Math.atan2(ay - cy, ax - cx), sweep, perCircle);
        points.remove(0);
        return points;
    }

    /**
     * B-spline / NURBS curve by de Boor's algorithm.
     * @param ctrl    control points { x, y, ... }
     * @param weights per control point, or null / empty for a non-rational curve
     * @return the curve; the control polygon if the knot vector does not fit
     */
    static List<double[]> nurbs(int degree, double[] knots, double[][] ctrl, double[] weights) {
        return nurbs(degree, knots, ctrl, weights, 2);
    }

    /** @param size how many coordinates of the control points count, 2 or 3 */
    static List<double[]> nurbs(int degree, double[] knots, double[][] ctrl, double[] weights, int size) {
        int n = ctrl.length;
        int p = degree;
        List<double[]> points = new ArrayList<>();
        if (p < 1 || n <= p || knots == null || knots.length != n + p + 1) {
            for (double[] c : ctrl) {
                points.add(java.util.Arrays.copyOf(c, size));
            }
            return points;
        }
        boolean rational = weights != null && weights.length == n;
        double t0 = knots[p];
        double t1 = knots[n];
        int samples = (n - p) * SEGMENTS_PER_SPAN;
        double[][] d = new double[p + 1][size + 1];
        for (int s = 0; s <= samples; s++) {
            double t = t0 + (t1 - t0) * s / samples;
            int k = p;
            while (k < n - 1 && knots[k + 1] <= t) {
                k++;
            }
            for (int j = 0; j <= p; j++) {
                double[] c = ctrl[j + k - p];
                double w = rational ? weights[j + k - p] : 1.0;
                for (int m = 0; m < size; m++) {
                    d[j][m] = c[m] * w;
                }
                d[j][size] = w;
            }
            for (int r = 1; r <= p; r++) {
                for (int j = p; j >= r; j--) {
                    int i = j + k - p;
                    double den = knots[i + p - r + 1] - knots[i];
                    double a = den == 0.0 ? 0.0 : (t - knots[i]) / den;
                    for (int m = 0; m <= size; m++) {
                        d[j][m] = (1.0 - a) * d[j - 1][m] + a * d[j][m];
                    }
                }
            }
            double w = d[p][size] == 0.0 ? 1.0 : d[p][size];
            double[] q = new double[size];
            for (int m = 0; m < size; m++) {
                q[m] = d[p][m] / w;
            }
            points.add(q);
        }
        return points;
    }

    /** Knot parameters of a spline by fit points (spec §20.4.40): how far its points are apart in the parameter. */
    static final int KNOTS_SQUARE_ROOT = 1, KNOTS_UNIFORM = 2;

    /**
     * The curve of a spline defined by fit points: the cubic spline through them, its parameter
     * growing by the length of each chord (or the root of it, or 1). A tangent is the derivative at
     * that end, its length counts; without one (null or zero) the curve ends without curvature.
     */
    static List<double[]> through(double[][] fit, double[] startTangent, double[] endTangent, int knotParameter) {
        List<double[]> p = distinct(fit);
        double[] h = new double[Math.max(0, p.size() - 1)];
        for (int i = 0; i < h.length; i++) {
            double chord = distance(p.get(i), p.get(i + 1));
            h[i] = knotParameter == KNOTS_UNIFORM ? 1.0 : knotParameter == KNOTS_SQUARE_ROOT ? Math.sqrt(chord) : chord;
        }
        return cubic(p, h, length(startTangent) > 0.0 ? startTangent : null, length(endTangent) > 0.0 ? endTangent : null);
    }

    /**
     * The curve of a spline leader: the cubic spline through the points with chord length
     * parameters, which starts in the direction of the first chord and ends in {@code endTangent},
     * or in the direction of the last chord when it is null.
     */
    static List<double[]> leader(double[][] fit, double[] endTangent) {
        List<double[]> p = distinct(fit);
        int n = p.size();
        if (n < 2) {
            return p;
        }
        double[] h = new double[n - 1];
        for (int i = 0; i < n - 1; i++) {
            h[i] = distance(p.get(i), p.get(i + 1));
        }
        double length = length(endTangent);
        double[] end = null;
        if (length > 0.0) {
            end = java.util.Arrays.copyOf(endTangent, 3);
            for (int m = 0; m < 3; m++) {
                end[m] /= length;
            }
        }
        return cubic(p, h, slope(p, h, 0), end != null ? end : slope(p, h, n - 2));
    }

    /** The points without those at the place of the one before. */
    private static List<double[]> distinct(double[][] fit) {
        List<double[]> p = new ArrayList<>();
        for (double[] q : fit) {
            if (p.isEmpty() || distance(q, p.get(p.size() - 1)) > 0.0) {
                p.add(q.clone());
            }
        }
        return p;
    }

    private static double distance(double[] a, double[] b) {
        double plan = Math.hypot(b[0] - a[0], b[1] - a[1]);
        return a.length > 2 && a[2] != b[2] ? Math.hypot(plan, b[2] - a[2]) : plan;
    }

    private static double length(double[] v) {
        return v == null ? 0.0 : v.length > 2 && v[2] != 0.0 ? Math.hypot(Math.hypot(v[0], v[1]), v[2]) : Math.hypot(v[0], v[1]);
    }

    private static double[] slope(List<double[]> p, double[] h, int i) {
        double[] a = p.get(i), b = p.get(i + 1), s = new double[a.length];
        for (int m = 0; m < s.length; m++) {
            s[m] = (b[m] - a[m]) / h[i];
        }
        return s;
    }

    /**
     * The two times continuously differentiable cubic spline through the points, h[i] of the
     * parameter apart, with the derivatives {@code first} and {@code last} at its ends, or no
     * second derivative there when null. The equations are those of de Boor, A Practical Guide to
     * Splines, IV.
     */
    private static List<double[]> cubic(List<double[]> p, double[] h, double[] first, double[] last) {
        int n = p.size();
        if (n < 2) {
            return p;
        }
        // the derivatives s: h[i] s[i-1] + 2 (h[i-1] + h[i]) s[i] + h[i-1] s[i+1] = 3 (h[i] slope[i-1] + h[i-1] slope[i]),
        // at a free end 2 s[0] + s[1] = 3 slope[0]
        int size = p.get(0).length;
        double[][] s = new double[n][size];
        double[] upper = new double[n];
        for (int i = 0; i < n; i++) {
            double lower, middle, above;
            double[] right = new double[size];
            double[] fixed = i == 0 ? first : i == n - 1 ? last : null;
            if (fixed != null) {
                lower = 0.0;
                middle = 1.0;
                above = 0.0;
                for (int m = 0; m < size; m++) {
                    right[m] = m < fixed.length ? fixed[m] : 0.0;
                }
            } else if (i == 0 || i == n - 1) {
                double[] chord = slope(p, h, i == 0 ? 0 : n - 2);
                lower = i == 0 ? 0.0 : 1.0;
                middle = 2.0;
                above = i == 0 ? 1.0 : 0.0;
                for (int m = 0; m < size; m++) {
                    right[m] = 3.0 * chord[m];
                }
            } else {
                double[] a = slope(p, h, i - 1), b = slope(p, h, i);
                lower = h[i];
                middle = 2.0 * (h[i - 1] + h[i]);
                above = h[i - 1];
                for (int m = 0; m < size; m++) {
                    right[m] = 3.0 * (h[i] * a[m] + h[i - 1] * b[m]);
                }
            }
            double pivot = middle - (i == 0 ? 0.0 : lower * upper[i - 1]);
            upper[i] = above / pivot;
            for (int m = 0; m < size; m++) {
                s[i][m] = (right[m] - (i == 0 ? 0.0 : lower * s[i - 1][m])) / pivot;
            }
        }
        for (int i = n - 2; i >= 0; i--) {
            for (int m = 0; m < size; m++) {
                s[i][m] -= upper[i] * s[i + 1][m];
            }
        }
        List<double[]> points = new ArrayList<>();
        points.add(p.get(0));
        for (int i = 0; i < n - 1; i++) {
            for (int k = 1; k <= SEGMENTS_OF_FIT; k++) {
                double t = (double) k / SEGMENTS_OF_FIT, u = 1.0 - t;
                double[] q = new double[size];
                for (int m = 0; m < size; m++) {
                    q[m] = u * u * (1.0 + 2.0 * t) * p.get(i)[m] + t * t * (3.0 - 2.0 * t) * p.get(i + 1)[m]
                            + h[i] * t * u * (u * s[i][m] - t * s[i + 1][m]);
                }
                points.add(q);
            }
        }
        return points;
    }
}
