package io.dwg.entities.concrete;

import io.dwg.core.type.Point3D;
import io.dwg.entities.AbstractDwgDimension;
import io.dwg.entities.DwgObjectType;

/**
 * ARC_DIMENSION (a class, spec §20.4.19), the arc length dimension: the common dimension data,
 * the dimension line arc point (10), the extension line points (13, 14), the arc center (15),
 * whether it is partial with the start and end angles, and whether it has a leader with its two
 * points (16, 17).
 */
public class DwgArcDimension extends AbstractDwgDimension {
    private boolean partial;
    private double startAngle;
    private double endAngle;
    private boolean leader;
    private Point3D point17 = Point3D.of(0, 0, 0);

    @Override
    public DwgObjectType objectType() { return DwgObjectType.ARC_DIMENSION; }

    /** DXF 70 */
    public boolean isPartial() { return partial; }
    /** DXF 40, radians */
    public double startAngle() { return startAngle; }
    /** DXF 41, radians */
    public double endAngle() { return endAngle; }
    /** DXF 71 */
    public boolean hasLeader() { return leader; }
    /** DXF 17: the second leader point (the first is {@link #point16()}). */
    public Point3D point17() { return point17; }

    public void setPartial(boolean partial) { this.partial = partial; }
    public void setStartAngle(double a) { this.startAngle = a; }
    public void setEndAngle(double a) { this.endAngle = a; }
    public void setLeader(boolean leader) { this.leader = leader; }
    public void setPoint17(Point3D p) { this.point17 = p; }
}
