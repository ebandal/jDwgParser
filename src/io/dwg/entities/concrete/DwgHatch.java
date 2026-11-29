package io.dwg.entities.concrete;

import io.dwg.entities.AbstractDwgEntity;
import io.dwg.entities.DwgObjectType;

/**
 * HATCH 엔티티 (타입 0x4C)
 * 닫힌 영역을 패턴이나 색상으로 채우기
 */
public class DwgHatch extends AbstractDwgEntity {
    private String patternName;
    private int hatchStyle;  // 0=normal, 1=outer, 2=ignore
    private double scale;
    private double angle;
    private int numBoundaryPaths;  // 경계 경로 개수

    @Override
    public DwgObjectType objectType() { return DwgObjectType.HATCH; }

    public String patternName() { return patternName; }
    public int hatchStyle() { return hatchStyle; }
    public double scale() { return scale; }
    public double angle() { return angle; }
    public int numBoundaryPaths() { return numBoundaryPaths; }

    public void setPatternName(String patternName) { this.patternName = patternName; }
    public void setHatchStyle(int hatchStyle) { this.hatchStyle = hatchStyle; }
    public void setScale(double scale) { this.scale = scale; }
    public void setAngle(double angle) { this.angle = angle; }
    public void setNumBoundaryPaths(int numBoundaryPaths) { this.numBoundaryPaths = numBoundaryPaths; }

    private double elevation;
    private double[] extrusion = io.dwg.entities.Extrusions.shared();
    private boolean solidFill;
    private boolean associative;
    private int patternType;
    private boolean doubleHatch;
    private int boundaryHandleCount;
    private final java.util.List<Loop> loops = new java.util.ArrayList<>();
    private final java.util.List<PatternLine> patternLines = new java.util.ArrayList<>();
    private Gradient gradient;
    private double pixelSize;
    private final java.util.List<double[]> seedPoints = new java.util.ArrayList<>();

    /** R2004+ gradient fill (spec §20.4.80); null when the file has none (R2000 and earlier). */
    public Gradient gradient() { return gradient; }
    public void setGradient(Gradient gradient) { this.gradient = gradient; }
    /** Pixel size, stored when a loop has flag 4. */
    public double pixelSize() { return pixelSize; }
    public void setPixelSize(double pixelSize) { this.pixelSize = pixelSize; }
    /** Seed points { x, y }. */
    public java.util.List<double[]> seedPoints() { return seedPoints; }

    public double elevation() { return elevation; }
    public double[] extrusion() { return io.dwg.entities.Extrusions.copy(extrusion); }
    public boolean isSolidFill() { return solidFill; }
    public boolean isAssociative() { return associative; }
    public int patternType() { return patternType; }
    public boolean isDoubleHatch() { return doubleHatch; }
    /** 경계를 이루는 객체의 핸들 수 (핸들 스트림에 그만큼 기록된다) */
    public int boundaryHandleCount() { return boundaryHandleCount; }
    /** 경계 루프. 좌표는 OCS. */
    public java.util.List<Loop> loops() { return loops; }
    /** 패턴을 이루는 평행선 묶음. 솔리드 채움이면 비어 있다. */
    public java.util.List<PatternLine> patternLines() { return patternLines; }

    public void setElevation(double elevation) { this.elevation = elevation; }
    public void setExtrusion(double[] extrusion) { this.extrusion = io.dwg.entities.Extrusions.share(extrusion); }
    public void setSolidFill(boolean solidFill) { this.solidFill = solidFill; }
    public void setAssociative(boolean associative) { this.associative = associative; }
    public void setPatternType(int patternType) { this.patternType = patternType; }
    public void setDoubleHatch(boolean doubleHatch) { this.doubleHatch = doubleHatch; }
    public void setBoundaryHandleCount(int boundaryHandleCount) { this.boundaryHandleCount = boundaryHandleCount; }

    /** 경계 루프 하나 : 폴리라인이거나 모서리의 나열 */
    public static class Loop {
        public int flags;
        public boolean polyline;
        public boolean closed;
        /** 폴리라인 루프 : { x, y, bulge } */
        public final java.util.List<double[]> vertices = new java.util.ArrayList<>();
        public final java.util.List<Edge> edges = new java.util.ArrayList<>();
        /** Handles of the objects that make up this loop (associative hatch). */
        public final java.util.List<Long> boundaryHandles = new java.util.ArrayList<>();
    }

    /** 루프의 모서리 */
    public static class Edge {
        public static final int LINE = 1, ARC = 2, ELLIPSE = 3, SPLINE = 4;
        public int type;
        /**
         * LINE : x1 y1 x2 y2 /
         * ARC : cx cy radius startAngle endAngle /
         * ELLIPSE : cx cy majorX majorY ratio startAngle endAngle
         */
        public double[] values;
        public boolean counterClockwise = true;
        public int degree;
        public boolean rational;
        public boolean periodic;
        public double[] knots;
        /** SPLINE : { x, y, weight } */
        public double[][] controlPoints;
        /** SPLINE, R2010+ : fit points { x, y }; the tangents are stored only when there are fit points. */
        public final java.util.List<double[]> fitPoints = new java.util.ArrayList<>();
        public double[] startTangent;
        public double[] endTangent;
    }

    /** R2004+ gradient fill. */
    public static class Gradient {
        public int gradientFill;
        public int reserved;
        public double angle;
        public double shift;
        public int singleColor;
        public double tint;
        public final java.util.List<GradientColor> colors = new java.util.ArrayList<>();
        public String name;
    }

    /** A color of a gradient. */
    public static class GradientColor {
        public double shift;
        public int index;
        public int rgb;
        /** The flag byte: 1 a color name follows, 2 a book name follows. */
        public int flags;
        public String colorName;
        public String bookName;
    }

    /** 패턴의 평행선 묶음 하나. 값은 이미 축척과 회전이 적용된 상태이다. */
    public static class PatternLine {
        public double angle;            // 라디안
        public double x, y;             // 첫 번째 선 위의 점
        public double offsetX, offsetY; // 한 선에서 다음 선까지
        public double[] dashes;         // > 0 선, < 0 틈, 0 점; 비어 있으면 실선
    }
}
