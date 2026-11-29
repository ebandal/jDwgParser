package io.dwg.entities.concrete;

import io.dwg.core.type.Point3D;
import io.dwg.entities.AbstractDwgEntity;
import io.dwg.entities.DwgObjectType;

import java.util.ArrayList;
import java.util.List;

/**
 * SPLINE 엔티티 (타입 0x24)
 * 제어점을 기반으로 한 B-spline 곡선
 */
public class DwgSpline extends AbstractDwgEntity {
    private int degree;  // B-spline 차수 (1-3)
    private List<Point3D> controlPoints = new io.dwg.entities.CompactLists.Points();
    private List<Point3D> fitPoints = new io.dwg.entities.CompactLists.Points();
    private double[] extrusion = io.dwg.entities.Extrusions.shared();
    private int flags;

    @Override
    public DwgObjectType objectType() { return DwgObjectType.SPLINE; }

    public int degree() { return degree; }
    public List<Point3D> controlPoints() { return controlPoints; }
    public List<Point3D> fitPoints() { return fitPoints; }
    public double[] extrusion() { return io.dwg.entities.Extrusions.copy(extrusion); }
    public int flags() { return flags; }

    public void setDegree(int degree) { this.degree = degree; }
    public void setControlPoints(List<Point3D> controlPoints) { this.controlPoints = controlPoints; }
    public void setFitPoints(List<Point3D> fitPoints) { this.fitPoints = fitPoints; }
    public void setExtrusion(double[] extrusion) { this.extrusion = io.dwg.entities.Extrusions.share(extrusion); }
    public void setFlags(int flags) { this.flags = flags; }

    public void addControlPoint(Point3D point) {
        this.controlPoints.add(point);
    }

    public void addFitPoint(Point3D point) {
        this.fitPoints.add(point);
    }

    private boolean rational;
    private boolean closed;
    private boolean periodic;
    private List<Double> knots = new io.dwg.entities.CompactLists.Doubles();
    private List<Double> weights = new io.dwg.entities.CompactLists.Doubles();   // 제어점마다 하나, 가중치가 없으면 비어 있음

    public boolean isRational() { return rational; }
    public boolean isClosed() { return closed; }
    public boolean isPeriodic() { return periodic; }
    public List<Double> knots() { return knots; }
    public List<Double> weights() { return weights; }
    public void setRational(boolean rational) { this.rational = rational; }
    public void setClosed(boolean closed) { this.closed = closed; }
    public void setPeriodic(boolean periodic) { this.periodic = periodic; }

    private int scenario = 1;
    private int knotParameter;
    private double knotTolerance;
    private double controlTolerance;
    private double fitTolerance;
    private double[] startTangent = {0, 0, 0};
    private double[] endTangent = {0, 0, 0};

    /**
     * The scenario as stored (spec §20.4.40): 1 control points and knots, 2 fit points. From
     * R2013 the flags and the knot parameter decide which data follows; the stored value stays.
     */
    public int scenario() { return scenario; }
    /** R2013+ knot parameter: 0 chord, 1 square root, 2 uniform, 15 custom. */
    public int knotParameter() { return knotParameter; }
    public double knotTolerance() { return knotTolerance; }
    public double controlTolerance() { return controlTolerance; }
    public double fitTolerance() { return fitTolerance; }
    public double[] startTangent() { return startTangent.clone(); }
    public double[] endTangent() { return endTangent.clone(); }

    public void setScenario(int scenario) { this.scenario = scenario; }
    public void setKnotParameter(int knotParameter) { this.knotParameter = knotParameter; }
    public void setKnotTolerance(double tolerance) { this.knotTolerance = tolerance; }
    public void setControlTolerance(double tolerance) { this.controlTolerance = tolerance; }
    public void setFitTolerance(double tolerance) { this.fitTolerance = tolerance; }
    public void setStartTangent(double[] tangent) { this.startTangent = tangent.clone(); }
    public void setEndTangent(double[] tangent) { this.endTangent = tangent.clone(); }
}
