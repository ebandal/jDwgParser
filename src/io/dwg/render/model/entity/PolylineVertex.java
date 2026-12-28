package io.dwg.render.model.entity;

/** VERTEX of an old-style POLYLINE. */
public class PolylineVertex extends Entity {
    /** a vertex of the fitted curve or surface */
    public static final int FLAG_SPLINE_FIT = 8;
    /** a spline frame control point : not part of the drawn curve */
    public static final int FLAG_SPLINE_FRAME = 16;

    public double[] point;
    public double bulge;
    public double startWidth;
    public double endWidth;
    public int flags;
}
