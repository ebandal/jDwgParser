package io.dwg.sections.objects.readers;

import io.dwg.sections.objects.ObjectWriteContext;
import io.dwg.core.io.BitWriter;
import io.dwg.core.io.BitStreamReader;
import io.dwg.core.type.DwgHandleRef;
import io.dwg.core.type.Point3D;
import io.dwg.core.version.DwgVersion;
import io.dwg.entities.AbstractDwgDimension;
import io.dwg.entities.DwgObject;
import io.dwg.sections.objects.EntityHeaderReader;
import io.dwg.sections.objects.ObjectReader;

/**
 * The seven DIMENSION types: the common entity data, the common dimension data of spec §20.4.22,
 * then the fields of the type ({@link #readTypeFields}).
 * <pre>
 *   R2010+  version RC
 *   extrusion 3BD, text midpoint 2RD, elevation BD, flags 1 RC, user text TV,
 *   text rotation BD, horizontal direction BD, insertion scale X, Y, Z BD, insertion rotation BD
 *   R2000+  attachment point BS, line spacing style BS, line spacing factor BD,
 *           actual measurement BD
 *   R2007+  unknown B, flip arrow 1 B, flip arrow 2 B
 *   12 point 2RD
 *   handles: DIMSTYLE, anonymous block
 * </pre>
 * The 2D points (11, 12, 16) take the elevation as Z.
 */
abstract class AbstractDimensionReader implements ObjectReader {

    @Override
    public final void read(DwgObject target, BitStreamReader r, DwgVersion v) throws Exception {
        EntityHeaderReader.readEntityHeader(r, v);
        EntityHeaderReader.readCommonEntityData(r, v);
        AbstractDwgDimension dim = (AbstractDwgDimension) target;

        if (v.from(DwgVersion.R2010)) {
            dim.setDimensionVersion(r.readRawChar());
        }
        dim.setExtrusion(r.read3BitDouble());
        double[] textMid = r.read2RawDouble();
        double elevation = r.readBitDouble();
        dim.setTextMidpoint(Point3D.of(textMid[0], textMid[1], elevation));
        dim.setFlags1(r.readRawChar());
        dim.setText(r.readVariableText());
        dim.setTextRotation(r.readBitDouble());
        dim.setHorizontalDirection(r.readBitDouble());
        dim.setInsertionScales(Point3D.of(r.readBitDouble(), r.readBitDouble(), r.readBitDouble()));
        dim.setInsertionRotation(r.readBitDouble());
        if (v.from(DwgVersion.R2000)) {
            dim.setAttachmentPoint(r.readBitShort());
            dim.setLineSpacingStyle(r.readBitShort());
            dim.setLineSpacingFactor(r.readBitDouble());
            dim.setActualMeasurement(r.readBitDouble());
        }
        if (v.from(DwgVersion.R2007)) {
            r.keep(r.getInput().readBit() ? 1 : 0); // unknown (DXF 73)
            dim.setFlipArrow1(r.getInput().readBit());
            dim.setFlipArrow2(r.getInput().readBit());
        }
        double[] p12 = r.read2RawDouble();
        dim.setPoint12(Point3D.of(p12[0], p12[1], elevation));

        readTypeFields(dim, r, v, elevation);
    }

    /** The fields of the dimension type, after the common dimension data. */
    protected abstract void readTypeFields(AbstractDwgDimension dim, BitStreamReader r, DwgVersion v, double elevation);

    protected static Point3D point(BitStreamReader r) {
        double[] p = r.read3BitDouble();
        return Point3D.of(p[0], p[1], p[2]);
    }

    @Override
    public void readHandles(DwgObject target, BitStreamReader r, DwgVersion v) throws Exception {
        AbstractDwgDimension dim = (AbstractDwgDimension) target;
        dim.setDimStyleHandle(r.readRef(target.handle()));
        dim.setBlockHandle(r.readRef(target.handle()));
    }

    /** Counterpart of {@link #readTypeFields}. */
    protected abstract void writeTypeFields(AbstractDwgDimension dim, BitWriter w, DwgVersion v, double elevation);

    @Override
    public boolean writes() { return getClass().getSuperclass() == AbstractDimensionReader.class; }

    @Override
    public final void write(DwgObject source, BitWriter w, DwgVersion v, ObjectWriteContext c) {
        EntityHeaderReader.writeEntityStart(source, w, v, c);
        AbstractDwgDimension dim = (AbstractDwgDimension) source;
        if (v.from(DwgVersion.R2010)) {
            w.writeRawChar(dim.dimensionVersion());
        }
        double[] x = dim.extrusion();
        w.write3BitDouble(x[0], x[1], x[2]);
        Point3D mid = orOrigin(dim.textMidpoint());
        double elevation = mid.z();
        w.write2RawDouble(mid.x(), mid.y());
        w.writeBitDouble(elevation);
        w.writeRawChar(dim.flags1());
        w.writeVariableText(dim.text() == null ? "" : dim.text());
        w.writeBitDouble(dim.textRotation());
        w.writeBitDouble(dim.horizontalDirection());
        Point3D scales = dim.insertionScales() == null ? Point3D.of(1, 1, 1) : dim.insertionScales();
        w.writeBitDouble(scales.x());
        w.writeBitDouble(scales.y());
        w.writeBitDouble(scales.z());
        w.writeBitDouble(dim.insertionRotation());
        if (v.from(DwgVersion.R2000)) {
            w.writeBitShort(dim.attachmentPoint());
            w.writeBitShort(dim.lineSpacingStyle());
            w.writeBitDouble(dim.lineSpacingFactor());
            w.writeBitDouble(dim.actualMeasurement());
        }
        if (v.from(DwgVersion.R2007)) {
            w.writeBit(w.kept(0) != 0);
            w.writeBit(dim.flipArrow1());
            w.writeBit(dim.flipArrow2());
        }
        Point3D p12 = orOrigin(dim.point12());
        w.write2RawDouble(p12.x(), p12.y());
        writeTypeFields(dim, w, v, elevation);
    }

    /** Codes 5 when nothing was recorded: not yet checked against a file. */
    @Override
    public void writeHandles(DwgObject source, BitWriter w, DwgVersion v) {
        AbstractDwgDimension dim = (AbstractDwgDimension) source;
        w.writeHandleReference(5, TextObjectReader.handle(dim.dimStyleHandle()), source.handle());
        w.writeHandleReference(5, TextObjectReader.handle(dim.blockHandle()), source.handle());
    }

    protected static Point3D orOrigin(Point3D p) {
        return p == null ? Point3D.of(0, 0, 0) : p;
    }

    protected static void point(BitWriter w, Point3D p) {
        w.write3BitDouble(orOrigin(p));
    }
}
