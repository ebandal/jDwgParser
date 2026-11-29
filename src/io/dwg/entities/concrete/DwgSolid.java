package io.dwg.entities.concrete;

import io.dwg.core.type.Point3D;
import io.dwg.entities.AbstractDwgEntity;
import io.dwg.entities.DwgObjectType;

/**
 * SOLID 엔티티 (타입 0x1F)
 * 3개 또는 4개의 점으로 정의된 채워진 다각형
 * (삼각형 또는 사각형)
 */
public class DwgSolid extends AbstractDwgEntity {
    private double thickness;
    private Point3D[] points = new Point3D[4];
    private double[] extrusion = io.dwg.entities.Extrusions.shared();

    @Override
    public DwgObjectType objectType() { return DwgObjectType.SOLID; }

    public Point3D[] points() { return points; }
    /** The thickness (DXF 39). */
    public double thickness() { return thickness; }
    public void setThickness(double thickness) { this.thickness = thickness; }
    public double[] extrusion() { return io.dwg.entities.Extrusions.copy(extrusion); }

    public void setPoints(Point3D[] points) {
        this.points = points;
    }

    public void setPoint(int index, Point3D point) {
        if (index >= 0 && index < 4) {
            this.points[index] = point;
        }
    }

    public void setExtrusion(double[] extrusion) {
        this.extrusion = io.dwg.entities.Extrusions.share(extrusion);
    }
}
