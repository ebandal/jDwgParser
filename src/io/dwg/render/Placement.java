package io.dwg.render;

import java.awt.geom.AffineTransform;

/**
 * Where the entities of a space or a block go: seen from above, by a transform of their X and Y;
 * otherwise into the model, which a {@link Camera} looks at.
 */
final class Placement {
    /** Null when a camera looks at the model. */
    final AffineTransform plan;
    final Camera camera;
    /** To WCS: 3 rows of 4. */
    private final double[] model;

    private Placement(AffineTransform plan, Camera camera, double[] model) {
        this.plan = plan;
        this.camera = camera;
        this.model = model;
    }

    static Placement of(AffineTransform plan) {
        return new Placement(plan, null, null);
    }

    static Placement of(Camera camera) {
        return new Placement(null, camera, new double[] { 1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1, 0 });
    }

    /** What is placed inside this by {@code inner}, seen from above. */
    Placement with(AffineTransform inner) {
        AffineTransform t = new AffineTransform(plan);
        t.concatenate(inner);
        return new Placement(t, null, null);
    }

    /** What is placed inside this by {@code inner}, 3 rows of 4, looked at by the camera. */
    Placement with(double[] inner) {
        return new Placement(null, camera, multiply(model, inner));
    }

    static double[] multiply(double[] a, double[] b) {
        double[] m = new double[12];
        for (int r = 0; r < 3; r++) {
            for (int c = 0; c < 4; c++) {
                m[4 * r + c] = a[4 * r] * b[c] + a[4 * r + 1] * b[4 + c] + a[4 * r + 2] * b[8 + c] + (c == 3 ? a[4 * r + 3] : 0.0);
            }
        }
        return m;
    }

    /** The matrix with these axes and this origin. */
    static double[] matrix(double[] x, double[] y, double[] z, double[] origin) {
        return new double[] { x[0], y[0], z[0], origin[0], x[1], y[1], z[1], origin[1], x[2], y[2], z[2], origin[2] };
    }

    static double[] translation(double x, double y, double z) {
        return new double[] { 1, 0, 0, x, 0, 1, 0, y, 0, 0, 1, z };
    }

    static double[] unit(double[] extrusion) {
        double length = extrusion == null ? 0.0 : Camera.length(extrusion);
        return length > 0.0 ? Camera.times(extrusion, 1.0 / length) : new double[] { 0.0, 0.0, 1.0 };
    }

    /** OCS to WCS. */
    static double[] ocs(double[] extrusion) {
        double[] n = unit(extrusion);
        double[][] a = Camera.axes(n);
        return matrix(a[0], a[1], n, new double[3]);
    }

    double[] point(double[] p) {
        double z = p.length > 2 ? p[2] : 0.0;
        double[] q = vector(p[0], p[1], z);
        for (int i = 0; i < 3; i++) {
            q[i] += model[4 * i + 3];
        }
        return q;
    }

    double[] vector(double x, double y, double z) {
        double[] q = new double[3];
        for (int i = 0; i < 3; i++) {
            q[i] = model[4 * i] * x + model[4 * i + 1] * y + model[4 * i + 2] * z;
        }
        return q;
    }

    /** The plane of an entity in OCS. */
    Camera.Plane plane(double[] extrusion, double elevation) {
        double[] n = unit(extrusion);
        double[][] a = Camera.axes(n);
        return plane(Camera.times(n, elevation), a[0], a[1]);
    }

    Camera.Plane plane(double[] origin, double[] u, double[] v) {
        return camera.plane(point(origin), vector(u[0], u[1], u[2]), vector(v[0], v[1], v[2]));
    }

    /** What is at (x, y) of the coordinates of this placement for a point in WCS: 2 rows of 4; null when it is flat. */
    double[] inverse() {
        double[] x = { model[0], model[4], model[8] }, y = { model[1], model[5], model[9] }, z = { model[2], model[6], model[10] };
        double det = Camera.dot(x, Camera.cross(y, z));
        if (!(Math.abs(det) > 0.0)) {
            return null;
        }
        double[] a = Camera.times(Camera.cross(y, z), 1.0 / det), b = Camera.times(Camera.cross(z, x), 1.0 / det);
        double[] o = { model[3], model[7], model[11] };
        return new double[] { a[0], a[1], a[2], -Camera.dot(a, o), b[0], b[1], b[2], -Camera.dot(b, o) };
    }
}
