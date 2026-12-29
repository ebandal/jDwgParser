package io.dwg.render;

import io.dwg.render.model.entity.Viewport;
import java.awt.Shape;
import java.awt.geom.AffineTransform;
import java.awt.geom.Path2D;
import java.awt.geom.PathIterator;
import java.awt.geom.Rectangle2D;
import java.util.ArrayList;
import java.util.List;

/**
 * The view of a VIEWPORT (spec §20.4.38) that does not look from above: from WCS to the paper, as a
 * parallel or a perspective projection.
 */
final class Camera {
    /** The diagonal of the picture behind a lens of 1 mm at a distance of 1 mm (settled on the samples). */
    private static final double FILM = 42.0;
    /** Nothing nearer to the eye than this part of its distance to the target is seen. */
    private static final double NEAR = 1e-3;

    /** Paper units per unit of the model, in a perspective at the target. */
    final double scale;
    private final double[] target;
    private final double[] x, y;                // the axes of the paper in WCS, turned by the twist angle
    private final double[] z;                   // to the viewer
    private final double distance;              // of the eye from the target, 0 in a parallel projection
    private final double left, down;            // where the target is on the paper

    Camera(Viewport v) {
        double length = length(v.direction);
        z = times(v.direction, 1.0 / length);
        // the axes come from the direction as those of an OCS come from its extrusion (settled on the samples)
        double[][] axes = axes(z);
        double c = Math.cos(v.twist), s = Math.sin(v.twist);
        x = new double[3];
        y = new double[3];
        for (int i = 0; i < 3; i++) {
            x[i] = c * axes[0][i] - s * axes[1][i];
            y[i] = s * axes[0][i] + c * axes[1][i];
        }
        target = v.target;
        boolean perspective = v.perspective && v.lens > 0.0;
        distance = perspective ? length : 0.0;
        scale = perspective ? Math.hypot(v.width, v.height) * v.lens / (FILM * length) : v.height / v.viewHeight;
        left = v.center[0] - scale * v.viewCenter[0];
        down = v.center[1] - scale * v.viewCenter[1];
    }

    static double length(double[] v) {
        return Math.sqrt(dot(v, v));
    }

    static double dot(double[] a, double[] b) {
        return a[0] * b[0] + a[1] * b[1] + a[2] * b[2];
    }

    static double[] times(double[] v, double f) {
        return new double[] { v[0] * f, v[1] * f, v[2] * f };
    }

    static double[] cross(double[] a, double[] b) {
        return new double[] { a[1] * b[2] - a[2] * b[1], a[2] * b[0] - a[0] * b[2], a[0] * b[1] - a[1] * b[0] };
    }

    /** The X and Y axis of the object coordinate system of an extrusion (arbitrary axis algorithm). */
    static double[][] axes(double[] unit) {
        double[] ax = Math.abs(unit[0]) < 1.0 / 64.0 && Math.abs(unit[1]) < 1.0 / 64.0
                ? new double[] { unit[2], 0.0, -unit[0] } : new double[] { -unit[1], unit[0], 0.0 };
        ax = times(ax, 1.0 / length(ax));
        return new double[][] { ax, cross(unit, ax) };
    }

    /** A point on the paper before the division: { x, y, how far from the eye }, 1 at the target. */
    private double[] project(double[] p) {
        double[] d = { p[0] - target[0], p[1] - target[1], p[2] - target[2] };
        double w = distance > 0.0 ? 1.0 - dot(d, z) / distance : 1.0;
        return new double[] { scale * dot(d, x) + left * w, scale * dot(d, y) + down * w, w };
    }

    /** How far two points of the model are apart on the paper; 0 when one is not seen. */
    double distance(double[] a, double[] b) {
        double[] p = project(a), q = project(b);
        return p[2] < NEAR || q[2] < NEAR ? 0.0 : Math.hypot(q[0] / q[2] - p[0] / p[2], q[1] / q[2] - p[1] / p[2]);
    }

    /** Lines, or the edge of an area, through points in WCS. */
    Path2D.Double lines(List<double[][]> wires, boolean area) {
        Path2D.Double out = new Path2D.Double();
        for (double[][] wire : wires) {
            List<double[]> points = new ArrayList<>();
            for (double[] p : wire) {
                points.add(project(p));
            }
            append(out, points, false, area);
        }
        return out.getCurrentPoint() == null ? null : out;
    }

    /** Adds what lies before the eye. */
    private void append(Path2D.Double out, List<double[]> points, boolean closed, boolean area) {
        int n = points.size();
        if (distance > 0.0) {
            boolean cut = false;
            for (double[] p : points) {
                cut |= p[2] < NEAR;
            }
            if (cut) {
                List<double[]> kept = new ArrayList<>();
                for (int i = 0; i < (closed || area ? n : n - 1); i++) {
                    double[] a = points.get(i), b = points.get((i + 1) % n);
                    boolean first = a[2] >= NEAR, second = b[2] >= NEAR;
                    if (first) {
                        kept.add(a);
                    }
                    if (first != second) {
                        double t = (NEAR - a[2]) / (b[2] - a[2]);
                        kept.add(new double[] { a[0] + t * (b[0] - a[0]), a[1] + t * (b[1] - a[1]), NEAR });
                    }
                    if (!area && first && !second) {
                        add(out, kept, false);
                        kept = new ArrayList<>();
                    }
                }
                if (!area && !closed && points.get(n - 1)[2] >= NEAR) {
                    kept.add(points.get(n - 1));
                } else if (!area && closed && !kept.isEmpty() && points.get(0)[2] >= NEAR) {
                    kept.add(points.get(0));
                }
                add(out, kept, area);
                return;
            }
        }
        add(out, points, closed || area);
    }

    private static void add(Path2D.Double out, List<double[]> points, boolean close) {
        for (int i = 0; i < points.size(); i++) {
            double[] p = points.get(i);
            if (i == 0) {
                out.moveTo(p[0] / p[2], p[1] / p[2]);
            }
            if (i > 0 || points.size() == 1) {
                out.lineTo(p[0] / p[2], p[1] / p[2]);
            }
        }
        if (close && !points.isEmpty()) {
            out.closePath();
        }
    }

    /**
     * A line without an end, or a ray, on the paper: { x, y, dx, dy, 0 } for one without an end there
     * either, { x, y, dx, dy, 1 } from (x, y) to (x + dx, y + dy); null when nothing of it is seen.
     */
    double[] endless(double[] base, double[] direction, boolean ray) {
        double[] p = project(base);
        double[] q = project(new double[] { base[0] + direction[0], base[1] + direction[1], base[2] + direction[2] });
        double[] d = { q[0] - p[0], q[1] - p[1], q[2] - p[2] };
        if (Math.abs(d[2]) < 1e-12 * length(direction)) {
            return p[2] < NEAR ? null : new double[] { p[0] / p[2], p[1] / p[2], d[0] / p[2], d[1] / p[2], 0.0 };
        }
        double t = (NEAR - p[2]) / d[2];            // where it passes the eye
        double[] far = { d[0] / d[2], d[1] / d[2] };    // where it and all lines parallel to it meet
        if (ray && d[2] < 0.0) {
            if (t < 0.0) {
                return null;
            }
            far = new double[] { p[0] / p[2], p[1] / p[2] };
        } else if (ray) {
            t = Math.max(t, 0.0);
        }
        double w = p[2] + t * d[2];
        double nearX = (p[0] + t * d[0]) / w, nearY = (p[1] + t * d[1]) / w;
        return new double[] { nearX, nearY, far[0] - nearX, far[1] - nearY, 1.0 };
    }

    /** A plane in the model with its own coordinates (u, v): origin + u * first axis + v * second axis. */
    Plane plane(double[] origin, double[] u, double[] v) {
        return new Plane(origin, u, v);
    }

    final class Plane {
        final double[] origin, u, v;
        /** To the paper; null in a perspective. */
        final AffineTransform affine;

        private Plane(double[] origin, double[] u, double[] v) {
            this.origin = origin;
            this.u = u;
            this.v = v;
            double[] o = project(origin);
            affine = distance > 0.0 ? null : new AffineTransform(scale * dot(u, x), scale * dot(u, y),
                    scale * dot(v, x), scale * dot(v, y), o[0], o[1]);
        }

        double[] point(double a, double b) {
            return new double[] { origin[0] + a * u[0] + b * v[0], origin[1] + a * u[1] + b * v[1],
                    origin[2] + a * u[2] + b * v[2] };
        }

        /** A figure of the plane on the paper; {@code area}: closed and filled. */
        Path2D.Double map(Shape figure, boolean area) {
            if (affine != null) {
                return new Path2D.Double(figure, affine);
            }
            Rectangle2D b = figure.getBounds2D();
            PathIterator it = figure.getPathIterator(null, Math.max(Math.max(b.getWidth(), b.getHeight()), 1e-9) / 4000.0);
            Path2D.Double out = new Path2D.Double(it.getWindingRule());
            List<double[]> points = new ArrayList<>();
            double[] c = new double[6];
            double[] start = { 0.0, 0.0 };
            for (; !it.isDone(); it.next()) {
                int type = it.currentSegment(c);
                if (type == PathIterator.SEG_CLOSE) {
                    append(out, points, true, area);
                    points = new ArrayList<>();
                    continue;
                }
                if (type == PathIterator.SEG_MOVETO) {
                    if (!points.isEmpty()) {
                        append(out, points, false, area);
                    }
                    points = new ArrayList<>();
                    start = new double[] { c[0], c[1] };
                } else if (points.isEmpty()) {      // goes on after a closed piece
                    points.add(project(point(start[0], start[1])));
                }
                points.add(project(point(c[0], c[1])));
            }
            if (!points.isEmpty()) {
                append(out, points, false, area);
            }
            return out;
        }

        /** The 3 x 3 matrix to the paper by rows; the third row is what the others are divided by. */
        double[] matrix() {
            double[] o = project(origin), a = project(point(1.0, 0.0)), b = project(point(0.0, 1.0));
            double[] m = new double[9];
            for (int i = 0; i < 3; i++) {
                m[3 * i] = a[i] - o[i];
                m[3 * i + 1] = b[i] - o[i];
                m[3 * i + 2] = o[i];
            }
            return m;
        }

        /** How far from the front it is seen: 1 straight, 0 from its edge. */
        double facing() {
            double[] n = cross(u, v);
            double l = length(n);
            return l > 0.0 ? Math.abs(dot(n, z)) / l : 0.0;
        }

        /** The paper units per unit of the plane when seen straight. */
        double size() {
            return scale * Math.sqrt(length(cross(u, v)));
        }
    }
}
