package io.dwg.render;

import io.dwg.render.model.Linetype;
import io.dwg.render.model.entity.Arc;
import io.dwg.render.model.entity.Circle;
import io.dwg.render.model.entity.Ellipse;
import io.dwg.render.model.entity.Entity;
import io.dwg.render.model.entity.Face3d;
import io.dwg.render.model.entity.Hatch;
import io.dwg.render.model.entity.Leader;
import io.dwg.render.model.entity.Line;
import io.dwg.render.model.entity.LwPolyline;
import io.dwg.render.model.entity.MText;
import io.dwg.render.model.entity.Picture;
import io.dwg.render.model.entity.Point;
import io.dwg.render.model.entity.PolyfaceMesh;
import io.dwg.render.model.entity.PolygonMesh;
import io.dwg.render.model.entity.Polyline;
import io.dwg.render.model.entity.ShapeFigure;
import io.dwg.render.model.entity.Solid;
import io.dwg.render.model.entity.Spline;
import io.dwg.render.model.entity.Text;
import io.dwg.render.model.entity.Wipeout;
import io.dwg.render.model.entity.Wireframe;
import java.awt.Color;
import java.awt.Shape;
import java.awt.geom.AffineTransform;
import java.awt.geom.Area;
import java.awt.geom.Path2D;
import java.awt.geom.PathIterator;
import java.awt.geom.Rectangle2D;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.function.UnaryOperator;

/**
 * Draws entities a {@link Camera} looks at, all as lines, areas and texts in their planes: nothing
 * hides what is behind it but what is drawn later. What the file does not say (settled on the samples):
 * the filled areas of SOLIDs and wide polylines are only filled when seen straight, otherwise their
 * edges are drawn; hatches and texts are always filled.
 */
final class ModelView {
    /**
     * The side of something thick, or the area of a wide arc, has a line at each piece of an arc. A
     * quarter of a circle has this times the root of its radius on the paper in millimetres pieces.
     * Settled on drawings of 150 dots per inch; it may be finer for more.
     */
    private static final double SIDES = 2.22;
    private static final double STRAIGHT = 1.0 - 1e-9;
    /** Areas seen from their edge, nearer than this, are lines. */
    private static final double EDGE = 1e-3;
    private static final int MAX_PICTURE = 4000;

    private final Renderer r;
    private Camera camera;                      // that of the entity being added
    private final List<Clip> clips = new ArrayList<>();

    ModelView(Renderer renderer) {
        r = renderer;
    }

    void start() {
        clips.clear();
    }

    // ---- the boundaries of clipped block references

    /** A boundary: what counts is where a point is seen along the Z axis of the block. */
    private static final class Clip {
        double[] toBlock;
        Area inside;
        boolean inverted;

        double[] at(double[] p, boolean direction) {
            double w = direction ? 0.0 : 1.0;
            return new double[] { toBlock[0] * p[0] + toBlock[1] * p[1] + toBlock[2] * p[2] + w * toBlock[3],
                    toBlock[4] * p[0] + toBlock[5] * p[1] + toBlock[6] * p[2] + w * toBlock[7] };
        }

        boolean shows(double[] p) {
            return inside.contains(p[0], p[1]) != inverted;
        }
    }

    void pushClip(Placement block, Shape boundary, boolean inverted) {
        Clip c = new Clip();
        c.toBlock = block.inverse();
        c.inside = new Area(boundary);
        c.inverted = inverted;
        clips.add(c);
    }

    void popClip() {
        clips.remove(clips.size() - 1);
    }

    /** What the clip leaves of a figure of the plane. */
    private Shape clipped(Camera.Plane plane, Shape figure, boolean area) {
        Shape rest = figure;
        for (Clip c : clips) {
            if (c.toBlock == null) {
                continue;
            }
            double[] o = c.at(plane.origin, false), u = c.at(plane.u, true), v = c.at(plane.v, true);
            AffineTransform to = new AffineTransform(u[0], u[1], v[0], v[1], o[0], o[1]);
            if (area) {
                double size = Math.max(Math.hypot(u[0], u[1]), Math.hypot(v[0], v[1]));
                if (Math.abs(to.getDeterminant()) > 1e-9 * size * size) {
                    AffineTransform back = new AffineTransform();
                    try {
                        back = to.createInverse();
                    } catch (java.awt.geom.NoninvertibleTransformException e) {
                        continue;
                    }
                    Area a = new Area(rest);
                    if (c.inverted) {
                        a.subtract(new Area(back.createTransformedShape(c.inside)));
                    } else {
                        a.intersect(new Area(back.createTransformedShape(c.inside)));
                    }
                    rest = a;
                } else {                // it stands upright on the block: all of it or nothing
                    Rectangle2D b = rest.getBounds2D();
                    double[] middle = { b.getCenterX(), b.getCenterY() };
                    to.transform(middle, 0, middle, 0, 1);
                    rest = c.shows(middle) ? rest : new Path2D.Double();
                }
                continue;
            }
            List<double[][]> left = new ArrayList<>();
            for (double[][] wire : pieces(rest)) {
                cut(wire, c, p -> {
                    double[] q = new double[2];
                    to.transform(p, 0, q, 0, 1);
                    return q;
                }, left);
            }
            rest = path(left);
        }
        return rest;
    }

    private List<double[][]> clipped(List<double[][]> wires) {
        List<double[][]> rest = wires;
        for (Clip c : clips) {
            if (c.toBlock != null) {
                List<double[][]> left = new ArrayList<>();
                for (double[][] wire : rest) {
                    cut(wire, c, p -> c.at(p, false), left);
                }
                rest = left;
            }
        }
        return rest;
    }

    /** Adds the pieces of the wire the clip shows. */
    private static void cut(double[][] wire, Clip c, UnaryOperator<double[]> toBlock, List<double[][]> out) {
        if (wire.length == 1) {
            if (c.shows(toBlock.apply(wire[0]))) {
                out.add(wire);
            }
            return;
        }
        List<double[][]> edges = pieces(c.inside);
        List<double[]> piece = new ArrayList<>();
        for (int i = 1; i < wire.length; i++) {
            double[] a = toBlock.apply(wire[i - 1]), b = toBlock.apply(wire[i]);
            double dx = b[0] - a[0], dy = b[1] - a[1];
            List<Double> at = new ArrayList<>();
            at.add(0.0);
            at.add(1.0);
            for (double[][] edge : edges) {
                for (int k = 1; k < edge.length; k++) {
                    double ex = edge[k][0] - edge[k - 1][0], ey = edge[k][1] - edge[k - 1][1];
                    double det = dx * ey - dy * ex;
                    double fx = edge[k - 1][0] - a[0], fy = edge[k - 1][1] - a[1];
                    double t = (fx * ey - fy * ex) / det, s = (fx * dy - fy * dx) / det;
                    if (det != 0.0 && t > 0.0 && t < 1.0 && s >= 0.0 && s <= 1.0) {
                        at.add(t);
                    }
                }
            }
            Collections.sort(at);
            for (int k = 1; k < at.size(); k++) {
                double from = at.get(k - 1), to = at.get(k), middle = (from + to) / 2;
                if (to <= from) {
                    continue;
                }
                if (c.shows(new double[] { a[0] + middle * dx, a[1] + middle * dy })) {
                    if (piece.isEmpty()) {
                        piece.add(between(wire[i - 1], wire[i], from));
                    }
                    piece.add(between(wire[i - 1], wire[i], to));
                } else if (!piece.isEmpty()) {
                    out.add(piece.toArray(new double[0][]));
                    piece = new ArrayList<>();
                }
            }
        }
        if (!piece.isEmpty()) {
            out.add(piece.toArray(new double[0][]));
        }
    }

    private static double[] between(double[] a, double[] b, double t) {
        double[] p = new double[a.length];
        for (int i = 0; i < p.length; i++) {
            p[i] = t == 1.0 ? b[i] : a[i] + t * (b[i] - a[i]);
        }
        return p;
    }

    /** The lines of a figure, curves as short lines; a closed one ends where it starts. */
    private static List<double[][]> pieces(Shape figure) {
        Rectangle2D b = figure.getBounds2D();
        List<double[][]> wires = new ArrayList<>();
        List<double[]> wire = new ArrayList<>();
        double[] c = new double[6];
        double[] start = { 0.0, 0.0 };
        for (PathIterator it = figure.getPathIterator(null, Math.max(Math.max(b.getWidth(), b.getHeight()), 1e-9) / 4000.0);
                !it.isDone(); it.next()) {
            int type = it.currentSegment(c);
            if (type == PathIterator.SEG_MOVETO) {
                if (!wire.isEmpty()) {
                    wires.add(wire.toArray(new double[0][]));
                }
                wire = new ArrayList<>();
                start = new double[] { c[0], c[1] };
                wire.add(start);
            } else if (type == PathIterator.SEG_CLOSE) {
                double[] last = wire.get(wire.size() - 1);
                if (last[0] != start[0] || last[1] != start[1]) {
                    wire.add(start);
                }
            } else {
                wire.add(new double[] { c[0], c[1] });
            }
        }
        if (!wire.isEmpty()) {
            wires.add(wire.toArray(new double[0][]));
        }
        return wires;
    }

    private static Path2D.Double path(List<double[][]> wires) {
        Path2D.Double path = new Path2D.Double();
        for (double[][] wire : wires) {
            path.moveTo(wire[0][0], wire[0][1]);
            for (int i = wire.length == 1 ? 0 : 1; i < wire.length; i++) {
                path.lineTo(wire[i][0], wire[i][1]);
            }
        }
        return path;
    }

    // ---- drawing

    private void item(int kind, Shape onPaper, Color color) {
        if (onPaper != null && !onPaper.getPathIterator(null).isDone()) {
            r.addItem(kind, onPaper, color);
        }
    }

    private void fill(Camera.Plane plane, Shape area, Color color) {
        if (plane.facing() < EDGE) {
            item(Renderer.STROKE, plane.map(clipped(plane, area, false), false), color);
        } else {
            item(Renderer.FILL, plane.map(clipped(plane, area, true), true), color);
        }
    }

    /** @param side how far the figure goes on as something thick, in WCS, or null */
    private void lines(Camera.Plane plane, Shape figure, double[] side, Color color) {
        if (side == null) {
            item(Renderer.STROKE, plane.map(clipped(plane, figure, false), false), color);
            return;
        }
        List<double[][]> wires = new ArrayList<>();
        for (double[][] piece : pieces(figure)) {
            double[][] wire = new double[piece.length][];
            for (int i = 0; i < piece.length; i++) {
                wire[i] = plane.point(piece[i][0], piece[i][1]);
            }
            wires.add(wire);
        }
        lines(wires, side, color);
    }

    /** Lines in WCS, with the edges of what stands on them when {@code side} is not null. */
    private void lines(List<double[][]> wires, double[] side, Color color) {
        List<double[][]> all = new ArrayList<>(wires);
        for (double[][] low : side == null ? Collections.<double[][]>emptyList() : wires) {
            double[][] high = new double[low.length][];
            for (int i = 0; i < low.length; i++) {
                double[] p = low[i];
                high[i] = new double[] { p[0] + side[0], p[1] + side[1], p[2] + side[2] };
                all.add(new double[][] { p, high[i] });
            }
            all.add(high);
        }
        item(Renderer.STROKE, camera.lines(clipped(all), false), color);
    }

    /**
     * Lines with the linetype of the entity being added.
     *
     * @param along the lines as the linetype is laid along them, each by itself
     * @param round whether the line has no ends
     */
    private void dashed(Camera.Plane plane, Shape figure, Shape along, boolean round, double[] side, Color color) {
        if (r.dash == null || !r.isDrawing()) {
            lines(plane, figure, side, color);
            return;
        }
        List<double[][]> out = new ArrayList<>();
        double[] normal = Camera.cross(plane.u, plane.v);
        for (double[][] piece : pieces(along)) {
            double[][] wire = new double[piece.length][];
            for (int i = 0; i < wire.length; i++) {
                wire[i] = plane.point(piece[i][0], piece[i][1]);
            }
            dashes(wire, round, normal, color, out);
        }
        lines(out, side, color);
    }

    /** A text or shape of a linetype at a point of a line in WCS, standing on the line in the plane of the entity. */
    private void symbol(Linetype.Symbol s, double[] at, double[] direction, double[] normal, double units, Color color) {
        double[] middle = new double[2];
        boolean[] stroked = new boolean[1];
        Shape figure = r.symbolShape(s, middle, stroked);
        double[] y = Camera.cross(normal, direction);
        if (figure == null || !(Camera.length(y) > 0.0)) {
            return;
        }
        double[][] axes = Camera.axes(Placement.unit(normal));
        double dx = Camera.dot(direction, axes[0]), dy = Camera.dot(direction, axes[1]);
        double line = Math.atan2(dy, dx);
        AffineTransform t = AffineTransform.getRotateInstance(-line);
        t.scale(units, units);
        Renderer.placeSymbol(t, s, line, s.upright && Renderer.isUpsideDown(dx, dy, null), middle);
        Shape placed = t.createTransformedShape(figure);
        Camera.Plane plane = camera.plane(at, Placement.unit(direction), Placement.unit(y));
        if (stroked[0]) {
            lines(plane, placed, null, color);
        } else {
            fill(plane, placed, color);
        }
    }

    /** Lines through points in WCS; {@code corners}: the linetype starts anew at each of them. */
    private void chain(List<double[]> points, boolean linetype, boolean corners, Color color) {
        double[][] wire = points.toArray(new double[0][]);
        List<double[][]> out = new ArrayList<>();
        if (r.dash == null || !linetype || !r.isDrawing()) {
            out.add(wire);
        } else if (corners) {
            for (int i = 1; i < wire.length; i++) {
                dashes(new double[][] { wire[i - 1], wire[i] }, false, null, color, out);
            }
        } else {
            dashes(wire, false, null, color, out);
        }
        lines(out, null, color);
    }

    /**
     * Cuts a line in WCS into dashes: laid out straight, then put back in its place. Its length counts
     * in the model, or on the paper when the dashes are to be as long as those on the paper.
     *
     * How long they are in a perspective view is not yet checked against a file.
     *
     * @param normal of the plane the texts and shapes of a linetype lie in, or null without them
     */
    private void dashes(double[][] wire, boolean round, double[] normal, Color color, List<double[][]> out) {
        boolean onPaper = r.isPaperLinetypeScale();
        double[] at = new double[wire.length];
        for (int i = 1; i < wire.length; i++) {
            double[] a = wire[i - 1], b = wire[i];
            double length = Camera.length(new double[] { b[0] - a[0], b[1] - a[1], b[2] - a[2] });
            at[i] = at[i - 1] + (onPaper ? camera.distance(a, b) : length);
        }
        Linetype l = r.dash;
        double total = at[wire.length - 1], units = onPaper ? r.dashScale : r.dashScale / camera.scale;
        double shortest = Renderer.MIN_DASH_PATTERN / r.pixels() / (onPaper ? 1.0 : camera.scale);
        java.awt.geom.Line2D straight = new java.awt.geom.Line2D.Double(0.0, 0.0, total, 0.0);
        Shape cut = Dashes.apply(straight, straight, l.dashes, units, true, round, shortest, Renderer.MAX_DASH_REPEATS,
                l.symbols == null || normal == null ? null : (k, x, y, dx, dy) -> {
                    if (l.symbols[k] != null) {
                        int i = pieceAt(at, x);
                        double[] a = wire[i - 1], b = wire[i];
                        symbol(l.symbols[k], on(wire, at, x), new double[] { b[0] - a[0], b[1] - a[1], b[2] - a[2] }, normal,
                                r.dashScale / camera.scale, color);
                    }
                });
        for (double[][] piece : pieces(cut)) {
            double from = piece[0][0], to = piece[piece.length - 1][0];
            List<double[]> part = new ArrayList<>();
            part.add(on(wire, at, from));
            for (int i = 0; i < at.length; i++) {
                if (at[i] > from && at[i] < to) {
                    part.add(wire[i]);
                }
            }
            part.add(on(wire, at, to));
            out.add(part.toArray(new double[0][]));
        }
    }

    private static int pieceAt(double[] at, double length) {
        int i = 1;
        while (i < at.length - 1 && at[i] < length) {
            i++;
        }
        return i;
    }

    private static double[] on(double[][] wire, double[] at, double length) {
        int i = pieceAt(at, length);
        double piece = at[i] - at[i - 1];
        return piece > 0.0 ? between(wire[i - 1], wire[i], Math.min(1.0, (length - at[i - 1]) / piece)) : wire[i];
    }

    private void wires(List<double[][]> wires, Color color) {
        item(Renderer.STROKE, camera.lines(clipped(wires), false), color);
    }

    // ---- the entities

    void add(Entity e, Placement at, Color color) {
        camera = at.camera;
        if (e instanceof Line) {
            Line l = (Line) e;
            line(l.start, l.end, l.extrusion, l.thickness, at, color);
        } else if (e instanceof Point) {
            Point p = (Point) e;
            if (p.thickness != 0.0) {
                double[] n = Camera.times(Placement.unit(p.extrusion), p.thickness);
                wires(Collections.singletonList(new double[][] { at.point(p.position),
                        at.point(new double[] { p.position[0] + n[0], p.position[1] + n[1], p.position[2] + n[2] }) }), color);
            } else {
                wires(Collections.singletonList(new double[][] { at.point(p.position) }), color);
            }
        } else if (e instanceof Circle) {
            circle((Circle) e, at, color);
        } else if (e instanceof Ellipse) {
            Ellipse l = (Ellipse) e;
            double[] minor = Camera.times(Camera.cross(Placement.unit(l.extrusion), l.majorAxis), l.ratio);
            double sweep = Curves.ccwSweep(l.startParam, l.endParam);
            boolean full = Math.abs(sweep - 2.0 * Math.PI) < 1e-9;
            Path2D.Double path = path(Curves.arc(0.0, 0.0, 1.0, l.startParam, sweep), full);
            dashed(at.plane(l.center, l.majorAxis, minor), path, path, full, null, color);
        } else if (e instanceof LwPolyline) {
            LwPolyline p = (LwPolyline) e;
            double[][] widths = p.widths;
            if ((widths == null || widths.length == 0) && p.constWidth > 0.0) {
                widths = new double[p.points.length][];
                java.util.Arrays.fill(widths, new double[] { p.constWidth, p.constWidth });
            }
            double[] bulges = java.util.Arrays.copyOf(p.bulges == null ? new double[0] : p.bulges, p.points.length);
            polyline(at, p.extrusion, p.elevation, p.thickness, java.util.Arrays.asList(p.points), bulges, widths, p.isClosed(),
                    (p.flag & LwPolyline.FLAG_PLINEGEN) != 0, color);
        } else if (e instanceof Polyline) {
            Polyline p = (Polyline) e;
            if (p.threeD) {
                List<double[]> points = placed(p.points, at);
                if (p.closed && !points.isEmpty()) {
                    points.add(points.get(0));
                }
                chain(points, false, true, color);
            } else {
                double[] bulges = new double[p.points.size()];
                for (int i = 0; i < bulges.length; i++) {
                    bulges[i] = p.bulges.get(i);
                }
                polyline(at, p.extrusion, p.elevation, p.thickness, p.points, bulges, p.widths.toArray(new double[0][]), p.closed,
                        p.plinegen, color);
            }
        } else if (e instanceof Spline) {
            Spline s = (Spline) e;
            chain(placed(s.controlPoints.length > 0 ? Curves.nurbs(s.degree, s.knots, s.controlPoints, s.weights, 3)
                    : Curves.through(s.fitPoints, s.startTangent, s.endTangent, s.knotParameter), at), true, false, color);
        } else if (e instanceof Leader) {
            Leader l = (Leader) e;
            boolean curved = Renderer.isCurved(l);
            chain(placed(curved ? Curves.leader(l.points, l.endTangent) : java.util.Arrays.asList(l.points), at), true, !curved, color);
        } else if (e instanceof Solid) {
            Solid s = (Solid) e;
            List<double[]> corners = java.util.Arrays.asList(s.corners[0], s.corners[1], s.corners[3], s.corners[2]);
            Camera.Plane plane = at.plane(s.extrusion, s.elevation);
            if (plane.facing() > STRAIGHT) {
                fill(plane, path(corners, true), color);
            } else {
                lines(plane, path(corners, true), side(at, s.extrusion, s.thickness), color);
            }
        } else if (e instanceof Text) {
            text((Text) e, at, color);
        } else if (e instanceof MText) {
            mtext((MText) e, at, color);
        } else if (e instanceof ShapeFigure) {
            ShapeFigure s = (ShapeFigure) e;
            Path2D.Double path = r.shapePath(s, new AffineTransform());
            if (path != null) {
                lines(at.plane(s.extrusion, s.insertion[2]), path, null, color);
            }
        } else if (e instanceof Hatch) {
            hatch((Hatch) e, at, color);
        } else if (e instanceof Wireframe) {
            List<double[][]> wires = placedWires(((Wireframe) e).wires, at);
            if (e instanceof Wipeout && ((Wipeout) e).masks || ((Wireframe) e).filled) {
                item(Renderer.FILL, camera.lines(wires, true), e instanceof Wipeout ? r.background : color);
            }
            if (!((Wireframe) e).filled && !(e instanceof Wipeout && !((Wipeout) e).frame)) {
                wires(wires, color);
            }
        } else if (e instanceof Face3d || e instanceof PolyfaceMesh || e instanceof PolygonMesh) {
            wires(placedWires(Renderer.edges(e), at), color);
        }
    }

    private static List<double[]> placed(List<double[]> points, Placement at) {
        List<double[]> out = new ArrayList<>();
        for (double[] p : points) {
            out.add(at.point(p));
        }
        return out;
    }

    private static List<double[][]> placedWires(List<double[][]> wires, Placement at) {
        List<double[][]> out = new ArrayList<>();
        for (double[][] wire : wires) {
            out.add(placed(java.util.Arrays.asList(wire), at).toArray(new double[0][]));
        }
        return out;
    }

    private static Path2D.Double path(List<double[]> points, boolean close) {
        Path2D.Double path = path(Collections.singletonList(points.toArray(new double[0][])));
        if (close) {
            path.closePath();
        }
        return path;
    }

    private static double[] side(Placement at, double[] extrusion, double thickness) {
        double[] n = Placement.unit(extrusion);
        return thickness == 0.0 ? null : at.vector(n[0] * thickness, n[1] * thickness, n[2] * thickness);
    }

    /** Its plane has the line as X axis; the texts of a linetype stand in it at a right angle to the extrusion. */
    private void line(double[] start, double[] end, double[] extrusion, double thickness, Placement at, Color color) {
        double[] d = { end[0] - start[0], end[1] - start[1], end[2] - start[2] };
        double length = Camera.length(d);
        if (!(length > 0.0)) {
            wires(Collections.singletonList(new double[][] { at.point(start) }), color);
            return;
        }
        double[] x = Camera.times(d, 1.0 / length), y = Camera.cross(Placement.unit(extrusion), x);
        if (Camera.length(y) < 1e-6) {
            y = Camera.axes(x)[0];
        }
        Path2D.Double path = new Path2D.Double(new java.awt.geom.Line2D.Double(0.0, 0.0, length, 0.0));
        dashed(at.plane(start, x, y), path, path, false, side(at, extrusion, thickness), color);
    }

    private void circle(Circle c, Placement at, Color color) {
        double start = 0.0, sweep = 2.0 * Math.PI;
        boolean full = !(c instanceof Arc);
        if (!full) {
            start = ((Arc) c).startAngle;
            sweep = Curves.ccwSweep(start, ((Arc) c).endAngle);
        }
        Camera.Plane plane = at.plane(c.extrusion, c.center[2]);
        double pieces = c.thickness == 0.0 ? Curves.SEGMENTS_PER_CIRCLE : 4.0 * Math.ceil(pieces(plane, c.radius));
        Path2D.Double path = path(Curves.ellipse(c.center[0], c.center[1], c.radius, 0.0, 0.0, c.radius, start, sweep, pieces), full);
        dashed(plane, path, path, full, side(at, c.extrusion, c.thickness), color);
    }

    /** The pieces of a quarter of a circle whose edges are drawn. */
    private double pieces(Camera.Plane plane, double radius) {
        return Math.max(1.0, Math.min(SIDES * Math.sqrt(radius * plane.size() * r.millimetres()), 250.0));
    }

    /** @param widths { start, end } of each segment, or null */
    private void polyline(Placement at, double[] extrusion, double elevation, double thickness, List<double[]> points,
            double[] bulges, double[][] widths, boolean closed, boolean through, Color color) {
        int n = points.size();
        if (n == 0) {
            return;
        }
        Camera.Plane plane = at.plane(extrusion, elevation);
        double[] side = side(at, extrusion, thickness);
        boolean wide = false;
        if (widths != null) {
            for (double[] w : widths) {
                wide |= w[0] > 0.0 || w[1] > 0.0;
            }
        }
        boolean edges = side != null || wide && plane.facing() <= STRAIGHT;
        List<List<double[]>> segments = new ArrayList<>();
        List<double[]> all = new ArrayList<>();
        all.add(points.get(0));
        for (int i = 0; i < (closed ? n : n - 1); i++) {
            double[] a = points.get(i), b = points.get((i + 1) % n);
            List<double[]> segment = new ArrayList<>();
            segment.add(a);
            if (bulges[i] == 0.0 || a[0] == b[0] && a[1] == b[1]) {
                segment.add(b);
            } else {
                double radius = Math.hypot(b[0] - a[0], b[1] - a[1]) / 2 / Math.abs(Math.sin(2 * Math.atan(bulges[i])));
                segment.addAll(Curves.bulge(a[0], a[1], b[0], b[1], bulges[i],
                        edges ? 4.0 * pieces(plane, radius) : Curves.SEGMENTS_PER_CIRCLE));
            }
            segments.add(segment);
            all.addAll(segment.subList(1, segment.size()));
        }
        if (wide) {
            wide(plane, segments, widths, closed, side, color);
            return;
        }
        Shape along = Renderer.along(points, i -> bulges[i], closed, through, new AffineTransform(), new AffineTransform());
        dashed(plane, path(all, false), along, closed && through, side, color);
    }

    /** A wide polyline: filled when seen straight, else the edges of its pieces. */
    private void wide(Camera.Plane plane, List<List<double[]>> segments, double[][] widths, boolean closed, double[] side, Color color) {
        Path2D.Double quads = new Path2D.Double(Path2D.WIND_NON_ZERO);
        for (int i = 0; i < segments.size() && i < widths.length; i++) {
            List<double[]> s = segments.get(i);
            int last = s.size() - 1;
            double[] before = i > 0 ? end(segments.get(i - 1)) : closed ? end(segments.get(segments.size() - 1)) : null;
            double[] after = i + 1 < segments.size() ? start(segments.get(i + 1)) : closed ? start(segments.get(0)) : null;
            for (int k = 0; k < last; k++) {
                double[] a = s.get(k), b = s.get(k + 1), here = direction(a, b);
                if (here == null) {
                    continue;
                }
                double[] m = across(k > 0 ? direction(s.get(k - 1), a) : before, here);
                double[] q = across(here, k + 1 < last ? direction(b, s.get(k + 2)) : after);
                double w0 = (widths[i][0] + (widths[i][1] - widths[i][0]) * k / last) / 2;
                double w1 = (widths[i][0] + (widths[i][1] - widths[i][0]) * (k + 1) / last) / 2;
                quads.moveTo(a[0] + m[0] * w0, a[1] + m[1] * w0);
                quads.lineTo(b[0] + q[0] * w1, b[1] + q[1] * w1);
                quads.lineTo(b[0] - q[0] * w1, b[1] - q[1] * w1);
                quads.lineTo(a[0] - m[0] * w0, a[1] - m[1] * w0);
                quads.closePath();
            }
        }
        if (plane.facing() > STRAIGHT) {
            fill(plane, quads, color);
        } else {
            lines(plane, quads, side, color);
        }
    }

    private static double[] start(List<double[]> segment) {
        return direction(segment.get(0), segment.get(1));
    }

    private static double[] end(List<double[]> segment) {
        return direction(segment.get(segment.size() - 2), segment.get(segment.size() - 1));
    }

    private static double[] direction(double[] a, double[] b) {
        double length = Math.hypot(b[0] - a[0], b[1] - a[1]);
        return length > 0.0 ? new double[] { (b[0] - a[0]) / length, (b[1] - a[1]) / length } : null;
    }

    /** From the middle of a wide line to its left edge where it turns from one direction to the other, for half the width 1. */
    private static double[] across(double[] from, double[] to) {
        double[] a = from == null ? to : from, b = to == null ? from : to;
        double cos = a[0] * b[0] + a[1] * b[1];
        if (cos < -0.9) {                       // a sharp turn: square ends
            b = a;
            cos = 1.0;
        }
        return new double[] { -(a[1] + b[1]) / (1.0 + cos), (a[0] + b[0]) / (1.0 + cos) };
    }

    private void text(Text t, Placement at, Color color) {
        Path2D.Double[] parts = r.textPath(t, new AffineTransform());
        if (parts == null) {
            return;
        }
        Camera.Plane plane = at.plane(t.extrusion, t.elevation);
        if (r.fontOf(t).isStroked()) {
            lines(plane, parts[0], null, color);
        } else {
            fill(plane, parts[0], color);
        }
        if (parts[1].getCurrentPoint() != null) {
            lines(plane, parts[1], null, color);
        }
    }

    private void mtext(MText m, Placement at, Color color) {
        List<MTextLayout.Piece> pieces = r.mtextPieces(m, null, new AffineTransform());
        double[] n = Placement.unit(m.extrusion);
        double[] x = Camera.length(m.xAxis) > 0.0 ? Placement.unit(m.xAxis) : Camera.axes(n)[0];
        Camera.Plane plane = at.plane(m.insertion, x, Camera.cross(n, x));
        if (!pieces.isEmpty() && r.isDrawing() && m.backgroundFlags != 0) {
            Rectangle2D box = Renderer.textBox(m, Renderer.joined(pieces).getBounds2D());
            r.drawTextBackground(m, plane.map(box, true), color);
        }
        for (MTextLayout.Piece piece : pieces) {
            Color c = piece.color == MTextLayout.OWN_COLOR ? color : r.colorOf(Renderer.resolve(piece.color, r.codeLayer, r.codeColor));
            if (piece.stroked) {
                lines(plane, piece.path, null, c);
            } else {
                fill(plane, piece.path, c);
            }
        }
    }

    private void hatch(Hatch h, Placement at, Color color) {
        Shape area = r.hatchArea(h);
        if (area == null) {
            return;
        }
        Camera.Plane plane = at.plane(h.extrusion, h.elevation);
        if (h.gradient != null) {
            fill(plane, area, r.colorOf(h.gradient[0]));
            if (r.isDrawing() && plane.facing() >= EDGE) {
                AffineTransform down = AffineTransform.getScaleInstance(1.0, -1.0);
                r.drawGradient(h, down.createTransformedShape(clipped(plane, area, true)),
                        s -> r.toOutput(plane.map(down.createTransformedShape(s), true)));
            }
        } else if (h.solidFill || plane.facing() < EDGE) {
            fill(plane, area, color);
        } else if (h.pattern.isEmpty()) {
            lines(plane, area, null, color);
        } else {
            area = clipped(plane, area, true);
            Shape onPaper = plane.map(area, true);
            if (!r.isDrawing()) {
                item(Renderer.PATTERN, onPaper, color);
                return;
            }
            Path2D.Double lines = Renderer.patternLines(h, area.getBounds2D(), plane.size() * r.pixels());
            if (lines == null) {
                item(Renderer.FILL, onPaper, Renderer.faint(color));
            } else {
                r.drawLinesIn(plane.map(lines, false), onPaper, color);
            }
        }
    }

    /** The place of an arrow head one unit long with its tip in the origin, pointing along X; null without a direction. */
    Placement arrow(Leader l, double[] tip, double[] next, Placement at) {
        double[] d = { tip[0] - next[0], tip[1] - next[1], tip[2] - next[2] };
        if (!(Camera.length(d) > 0.0)) {
            return null;
        }
        double[] x = Placement.unit(d), y = Camera.cross(Placement.unit(l.extrusion), x);
        y = Camera.length(y) < 1e-6 ? Camera.axes(x)[0] : Placement.unit(y);
        double s = l.arrowSize;
        return at.with(Placement.matrix(Camera.times(x, s), Camera.times(y, s), Camera.times(Camera.cross(x, y), s), tip));
    }

    /** The arrow head "closed filled": a third as wide as long. */
    Solid arrowHead() {
        Solid head = new Solid();
        double[] b = { -1.0, -1.0 / 6 };
        head.corners = new double[][] { { 0.0, 0.0 }, { -1.0, 1.0 / 6 }, b, b };
        return head;
    }

    /** Draws a picture; false when it cannot be read. */
    boolean picture(Picture p, PictureFiles.Found file, PictureFiles pictures, Placement at, Color color) {
        camera = at.camera;
        double h = file.height;
        // the coordinates of the plane are pixels, y down from the upper left corner
        Camera.Plane plane = at.plane(new double[] { p.origin[0] + p.v[0] * h, p.origin[1] + p.v[1] * h, p.origin[2] + p.v[2] * h },
                p.u, Camera.times(p.v, -1.0));
        if (plane.facing() < EDGE) {
            return true;
        }
        Area area = new Area(new Rectangle2D.Double(0.0, 0.0, file.width, file.height));
        if (p.clip != null) {
            List<double[]> points = new ArrayList<>();
            for (double[] q : p.clip) {
                points.add(new double[] { q[0] + 0.5, q[1] + 0.5 });
            }
            Area boundary = new Area(path(points, true));
            if (p.clipInverted) {
                area.subtract(boundary);
            } else {
                area = boundary;
            }
        }
        Shape onPaper = plane.map(clipped(plane, area, true), true);
        if (!r.isDrawing()) {
            item(Renderer.FILL, onPaper, color);
            return true;
        }
        BufferedImage picture = pictures.picture(file, p, color, r.background);
        if (picture == null) {
            return false;
        }
        AffineTransform size = AffineTransform.getScaleInstance((double) file.width / picture.getWidth(),
                (double) file.height / picture.getHeight());
        if (plane.affine != null) {
            AffineTransform t = new AffineTransform(plane.affine);
            t.concatenate(size);
            r.drawPicture(picture, t, onPaper);
        } else {
            perspective(picture, plane.matrix(), size, onPaper);
        }
        return true;
    }

    /** Draws a picture whose far side is smaller: pixel by pixel of the output. */
    private void perspective(BufferedImage picture, double[] m, AffineTransform size, Shape onPaper) {
        AffineTransform toPaper = r.fromOutput();
        Rectangle2D b = r.toOutput(onPaper).getBounds2D().createIntersection(r.output());
        if (toPaper == null || !(b.getWidth() > 0.0) || !(b.getHeight() > 0.0)) {
            return;
        }
        double step = Math.max(1.0, Math.max(b.getWidth(), b.getHeight()) / MAX_PICTURE);
        int w = (int) Math.ceil(b.getWidth() / step), h = (int) Math.ceil(b.getHeight() / step);
        // the inverse of the matrix, but for a factor
        double[] i = { m[4] * m[8] - m[5] * m[7], m[2] * m[7] - m[1] * m[8], m[1] * m[5] - m[2] * m[4],
                m[5] * m[6] - m[3] * m[8], m[0] * m[8] - m[2] * m[6], m[2] * m[3] - m[0] * m[5],
                m[3] * m[7] - m[4] * m[6], m[1] * m[6] - m[0] * m[7], m[0] * m[4] - m[1] * m[3] };
        BufferedImage out = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
        double[] p = new double[2];
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                p[0] = b.getX() + (x + 0.5) * step;
                p[1] = b.getY() + (y + 0.5) * step;
                toPaper.transform(p, 0, p, 0, 1);
                double d = i[6] * p[0] + i[7] * p[1] + i[8];
                int u = (int) Math.floor((i[0] * p[0] + i[1] * p[1] + i[2]) / d / size.getScaleX());
                int v = (int) Math.floor((i[3] * p[0] + i[4] * p[1] + i[5]) / d / size.getScaleY());
                // the pixels at the edge go on: the shape cuts the picture
                out.setRGB(x, y, picture.getRGB(Math.max(0, Math.min(picture.getWidth() - 1, u)),
                        Math.max(0, Math.min(picture.getHeight() - 1, v))));
            }
        }
        r.drawPictureOutput(out, new AffineTransform(step, 0.0, 0.0, step, b.getX(), b.getY()), onPaper);
    }
}
