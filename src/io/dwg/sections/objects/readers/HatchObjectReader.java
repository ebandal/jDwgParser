package io.dwg.sections.objects.readers;

import io.dwg.core.io.BitStreamReader;
import io.dwg.core.io.BitWriter;
import io.dwg.core.version.DwgVersion;
import io.dwg.entities.DwgObject;
import io.dwg.entities.DwgObjectType;
import io.dwg.entities.concrete.DwgHatch;
import io.dwg.sections.objects.EntityHeaderReader;
import io.dwg.sections.objects.ObjectReader;
import io.dwg.sections.objects.ObjectWriteContext;

/**
 * HATCH 엔티티 리더 (타입 0x4C)
 * 닫힌 영역을 패턴이나 색상으로 채우기
 */
public class HatchObjectReader implements ObjectReader {

    @Override
    public int objectType() { return DwgObjectType.HATCH.typeCode(); }

    @Override
    public void read(DwgObject target, BitStreamReader r, DwgVersion v) throws Exception {
        EntityHeaderReader.readEntityHeader(r, v);
        EntityHeaderReader.readCommonEntityData(r, v);

        DwgHatch hatch = (DwgHatch) target;

        // R2004+ : gradient fill data comes first (spec §20.4.75)
        if (v.from(DwgVersion.R2004)) {
            DwgHatch.Gradient g = new DwgHatch.Gradient();
            g.gradientFill = r.readBitLong();
            g.reserved = r.readBitLong();
            g.angle = r.readBitDouble();
            g.shift = r.readBitDouble();
            g.singleColor = r.readBitLong();
            g.tint = r.readBitDouble();
            int numColors = r.count(r.readBitLong(), 1);
            for (int i = 0; i < numColors; i++) {
                DwgHatch.GradientColor color = new DwgHatch.GradientColor();
                color.shift = r.readBitDouble();
                color.index = r.readBitShort();
                color.rgb = r.readBitLong();
                color.flags = r.getInput().readBits(8);
                if ((color.flags & 1) != 0) color.colorName = r.readVariableText();
                if ((color.flags & 2) != 0) color.bookName = r.readVariableText();
                g.colors.add(color);
            }
            g.name = r.readVariableText();
            hatch.setGradient(g);
        }

        hatch.setElevation(r.readBitDouble());
        hatch.setExtrusion(r.read3BitDouble());
        hatch.setPatternName(r.readVariableText());
        hatch.setSolidFill(r.getInput().readBit());
        hatch.setAssociative(r.getInput().readBit());

        int numLoops = r.count(r.readBitLong(), 1);
        hatch.setNumBoundaryPaths(numLoops);
        int boundaryHandles = 0;
        boolean pixelSize = false;
        for (int i = 0; i < numLoops; i++) {
            DwgHatch.Loop loop = new DwgHatch.Loop();
            loop.flags = r.readBitLong();
            pixelSize |= (loop.flags & 4) != 0;
            loop.polyline = (loop.flags & 2) != 0;
            if (loop.polyline) {
                // 1: bulges present; 0 is also allowed when all bulges are zero
                boolean bulges = r.readChoice(1) == 1;
                loop.closed = r.getInput().readBit();
                int n = r.count(r.readBitLong(), 1);
                for (int k = 0; k < n; k++) {
                    double[] p = r.read2RawDouble();
                    loop.vertices.add(new double[] { p[0], p[1], bulges ? r.readBitDouble() : 0.0 });
                }
            } else {
                loop.closed = true;
                int n = r.count(r.readBitLong(), 1);
                for (int k = 0; k < n; k++) {
                    loop.edges.add(readEdge(r, v));
                }
            }
            int handles = r.count(r.readBitLong(), 1);
            boundaryHandles += handles;
            for (int k = 0; k < handles; k++) {
                loop.boundaryHandles.add(0L);   // filled by readHandles
            }
            hatch.loops().add(loop);
        }
        hatch.setBoundaryHandleCount(boundaryHandles);

        hatch.setHatchStyle(r.readBitShort());
        hatch.setPatternType(r.readBitShort());
        if (!hatch.isSolidFill()) {
            hatch.setAngle(r.readBitDouble());
            hatch.setScale(r.readBitDouble());
            hatch.setDoubleHatch(r.getInput().readBit());
            int numLines = r.count(r.readBitShort(), 1);
            for (int i = 0; i < numLines; i++) {
                DwgHatch.PatternLine line = new DwgHatch.PatternLine();
                line.angle = r.readBitDouble();
                line.x = r.readBitDouble();
                line.y = r.readBitDouble();
                line.offsetX = r.readBitDouble();
                line.offsetY = r.readBitDouble();
                line.dashes = new double[r.count(r.readBitShort(), 1)];
                for (int k = 0; k < line.dashes.length; k++) {
                    line.dashes[k] = r.readBitDouble();
                }
                hatch.patternLines().add(line);
            }
        }
        if (pixelSize) {
            hatch.setPixelSize(r.readBitDouble());
        }
        int numSeeds = r.count(r.readBitLong(), 1);
        for (int i = 0; i < numSeeds; i++) {
            hatch.seedPoints().add(r.read2RawDouble());
        }
    }

    @Override
    public void readHandles(DwgObject target, BitStreamReader r, DwgVersion v) throws Exception {
        // boundary handles (soft pointers), loop after loop
        for (DwgHatch.Loop loop : ((DwgHatch) target).loops()) {
            for (int k = 0; k < loop.boundaryHandles.size(); k++) {
                loop.boundaryHandles.set(k, r.readHandleReference(target.handle()));
            }
        }
    }

    private static DwgHatch.Edge readEdge(BitStreamReader r, DwgVersion v) throws Exception {
        DwgHatch.Edge e = new DwgHatch.Edge();
        e.type = r.getInput().readBits(8);
        switch (e.type) {
            case DwgHatch.Edge.LINE:
                e.values = new double[] { r.readRawDouble(), r.readRawDouble(), r.readRawDouble(), r.readRawDouble() };
                break;
            case DwgHatch.Edge.ARC:
                e.values = new double[] { r.readRawDouble(), r.readRawDouble(),
                        r.readBitDouble(), r.readBitDouble(), r.readBitDouble() };
                e.counterClockwise = r.getInput().readBit();
                break;
            case DwgHatch.Edge.ELLIPSE:
                e.values = new double[] { r.readRawDouble(), r.readRawDouble(), r.readRawDouble(), r.readRawDouble(),
                        r.readBitDouble(), r.readBitDouble(), r.readBitDouble() };
                e.counterClockwise = r.getInput().readBit();
                break;
            case DwgHatch.Edge.SPLINE: {
                e.degree = r.readBitLong();
                e.rational = r.getInput().readBit();
                e.periodic = r.getInput().readBit();
                int numKnots = r.count(r.readBitLong(), 1);
                int numControl = r.count(r.readBitLong(), 1);
                e.knots = new double[numKnots];
                for (int i = 0; i < numKnots; i++) {
                    e.knots[i] = r.readBitDouble();
                }
                e.controlPoints = new double[numControl][];
                for (int i = 0; i < numControl; i++) {
                    double[] p = r.read2RawDouble();
                    e.controlPoints[i] = new double[] { p[0], p[1], e.rational ? r.readBitDouble() : 1.0 };
                }
                // R2010+ : fit points, then the start and end tangents only when there are fit
                // points. The spec lists the tangents always; read so, the 45 R2013 hatches with
                // spline edges of the samples fail, read this way all end exactly.
                if (v.from(DwgVersion.R2010)) {
                    int numFit = r.count(r.readBitLong(), 1);
                    for (int i = 0; i < numFit; i++) {
                        e.fitPoints.add(r.read2RawDouble());
                    }
                    if (numFit > 0) {
                        e.startTangent = r.read2RawDouble();
                        e.endTangent = r.read2RawDouble();
                    }
                }
                break;
            }
            default:
                throw new IllegalStateException("bad HATCH edge type " + e.type);
        }
        return e;
    }

    @Override
    public boolean writes() { return getClass() == HatchObjectReader.class; }

    @Override
    public void write(DwgObject source, BitWriter w, DwgVersion v, ObjectWriteContext c) {
        EntityHeaderReader.writeEntityStart(source, w, v, c);
        DwgHatch hatch = (DwgHatch) source;
        if (v.from(DwgVersion.R2004)) {
            DwgHatch.Gradient g = hatch.gradient() != null ? hatch.gradient() : new DwgHatch.Gradient();
            w.writeBitLong(g.gradientFill);
            w.writeBitLong(g.reserved);
            w.writeBitDouble(g.angle);
            w.writeBitDouble(g.shift);
            w.writeBitLong(g.singleColor);
            w.writeBitDouble(g.tint);
            w.writeBitLong(g.colors.size());
            for (DwgHatch.GradientColor color : g.colors) {
                w.writeBitDouble(color.shift);
                w.writeBitShort(color.index);
                w.writeBitLong(color.rgb);
                int flags = (color.flags & ~3) | (color.colorName != null ? 1 : 0) | (color.bookName != null ? 2 : 0);
                w.writeBits(flags, 8);
                if (color.colorName != null) w.writeVariableText(color.colorName);
                if (color.bookName != null) w.writeVariableText(color.bookName);
            }
            w.writeVariableText(g.name == null ? "" : g.name);
        }
        w.writeBitDouble(hatch.elevation());
        double[] x = hatch.extrusion();
        w.write3BitDouble(x[0], x[1], x[2]);
        w.writeVariableText(hatch.patternName() == null ? "" : hatch.patternName());
        w.writeBit(hatch.isSolidFill());
        w.writeBit(hatch.isAssociative());
        w.writeBitLong(hatch.loops().size());
        boolean pixelSize = false;
        for (DwgHatch.Loop loop : hatch.loops()) {
            int flags = loop.polyline ? loop.flags | 2 : loop.flags & ~2;
            w.writeBitLong(flags);
            pixelSize |= (flags & 4) != 0;
            if (loop.polyline) {
                boolean zero = true;
                for (double[] p : loop.vertices) {
                    zero &= Double.doubleToRawLongBits(p[2]) == 0L;
                }
                boolean allZero = zero;
                boolean bulges = w.writeChoice(1, code -> code == 1 || allZero, allZero ? 0 : 1) == 1;
                w.writeBit(loop.closed);
                w.writeBitLong(loop.vertices.size());
                for (double[] p : loop.vertices) {
                    w.write2RawDouble(p[0], p[1]);
                    if (bulges) {
                        w.writeBitDouble(p[2]);
                    }
                }
            } else {
                w.writeBitLong(loop.edges.size());
                for (DwgHatch.Edge e : loop.edges) {
                    writeEdge(e, w, v);
                }
            }
            w.writeBitLong(loop.boundaryHandles.size());
        }
        w.writeBitShort(hatch.hatchStyle());
        w.writeBitShort(hatch.patternType());
        if (!hatch.isSolidFill()) {
            w.writeBitDouble(hatch.angle());
            w.writeBitDouble(hatch.scale());
            w.writeBit(hatch.isDoubleHatch());
            w.writeBitShort(hatch.patternLines().size());
            for (DwgHatch.PatternLine line : hatch.patternLines()) {
                w.writeBitDouble(line.angle);
                w.writeBitDouble(line.x);
                w.writeBitDouble(line.y);
                w.writeBitDouble(line.offsetX);
                w.writeBitDouble(line.offsetY);
                double[] dashes = line.dashes == null ? new double[0] : line.dashes;
                w.writeBitShort(dashes.length);
                for (double d : dashes) {
                    w.writeBitDouble(d);
                }
            }
        }
        if (pixelSize) {
            w.writeBitDouble(hatch.pixelSize());
        }
        w.writeBitLong(hatch.seedPoints().size());
        for (double[] p : hatch.seedPoints()) {
            w.write2RawDouble(p[0], p[1]);
        }
    }

    /** Boundary handles: soft pointers (spec §20.4.75). */
    @Override
    public void writeHandles(DwgObject source, BitWriter w, DwgVersion v) {
        for (DwgHatch.Loop loop : ((DwgHatch) source).loops()) {
            for (long h : loop.boundaryHandles) {
                w.writeHandleReference(4, h, source.handle());
            }
        }
    }

    private static void writeEdge(DwgHatch.Edge e, BitWriter w, DwgVersion v) {
        w.writeBits(e.type, 8);
        double[] d = e.values;
        switch (e.type) {
            case DwgHatch.Edge.LINE:
                w.writeRawDouble(d[0]);
                w.writeRawDouble(d[1]);
                w.writeRawDouble(d[2]);
                w.writeRawDouble(d[3]);
                break;
            case DwgHatch.Edge.ARC:
                w.writeRawDouble(d[0]);
                w.writeRawDouble(d[1]);
                w.writeBitDouble(d[2]);
                w.writeBitDouble(d[3]);
                w.writeBitDouble(d[4]);
                w.writeBit(e.counterClockwise);
                break;
            case DwgHatch.Edge.ELLIPSE:
                w.writeRawDouble(d[0]);
                w.writeRawDouble(d[1]);
                w.writeRawDouble(d[2]);
                w.writeRawDouble(d[3]);
                w.writeBitDouble(d[4]);
                w.writeBitDouble(d[5]);
                w.writeBitDouble(d[6]);
                w.writeBit(e.counterClockwise);
                break;
            case DwgHatch.Edge.SPLINE:
                w.writeBitLong(e.degree);
                w.writeBit(e.rational);
                w.writeBit(e.periodic);
                w.writeBitLong(e.knots.length);
                w.writeBitLong(e.controlPoints.length);
                for (double k : e.knots) {
                    w.writeBitDouble(k);
                }
                for (double[] p : e.controlPoints) {
                    w.write2RawDouble(p[0], p[1]);
                    if (e.rational) {
                        w.writeBitDouble(p[2]);
                    }
                }
                if (v.from(DwgVersion.R2010)) {
                    w.writeBitLong(e.fitPoints.size());
                    for (double[] p : e.fitPoints) {
                        w.write2RawDouble(p[0], p[1]);
                    }
                    if (!e.fitPoints.isEmpty()) {
                        double[] s = e.startTangent == null ? new double[2] : e.startTangent;
                        double[] t = e.endTangent == null ? new double[2] : e.endTangent;
                        w.write2RawDouble(s[0], s[1]);
                        w.write2RawDouble(t[0], t[1]);
                    }
                }
                break;
            default:
                throw new IllegalStateException("bad HATCH edge type " + e.type);
        }
    }
}
