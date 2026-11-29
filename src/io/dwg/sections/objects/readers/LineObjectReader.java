package io.dwg.sections.objects.readers;

import io.dwg.core.io.BitStreamReader;
import io.dwg.core.io.BitWriter;
import io.dwg.core.type.Point3D;
import io.dwg.core.version.DwgVersion;
import io.dwg.entities.AbstractDwgEntity;
import io.dwg.entities.DwgObject;
import io.dwg.entities.DwgObjectType;
import io.dwg.entities.concrete.DwgLine;
import io.dwg.sections.objects.EntityHeaderReader;
import io.dwg.sections.objects.ObjectReader;
import io.dwg.sections.objects.ObjectWriteContext;

/** LINE (spec §20.4.21). */
public class LineObjectReader implements ObjectReader {

    @Override
    public int objectType() { return DwgObjectType.LINE.typeCode(); }

    @Override
    public void read(DwgObject target, BitStreamReader r, DwgVersion v) throws Exception {
        EntityHeaderReader.readEntityHeader(r, v);
        EntityHeaderReader.readCommonEntityData(r, v);

        DwgLine line = (DwgLine) target;
        if (v.until(DwgVersion.R14)) {
            double[] start = r.read3BitDouble();
            double[] end   = r.read3BitDouble();
            line.setStart(Point3D.of(start[0], start[1], start[2]));
            line.setEnd(Point3D.of(end[0], end[1], end[2]));
        } else {
            boolean zAreZero = r.readShortFormFlag();
            // 끝점은 시작점을 기본값으로 하는 DD로 저장된다
            double sx = r.readRawDouble();
            double ex = r.readDD(sx);
            double sy = r.readRawDouble();
            double ey = r.readDD(sy);
            double sz = zAreZero ? 0.0 : r.readRawDouble();
            double ez = zAreZero ? 0.0 : r.readDD(sz);
            line.setStart(Point3D.of(sx, sy, sz));
            line.setEnd(Point3D.of(ex, ey, ez));
        }
        line.setThickness(r.readBitThickness());
        line.setExtrusion(r.readBitExtrusion());
    }

    @Override
    public boolean writes() { return getClass() == LineObjectReader.class; }

    @Override
    public void write(DwgObject source, BitWriter w, DwgVersion v, ObjectWriteContext c) {
        EntityHeaderReader.writeEntityHeader(source, w, v, c);
        EntityHeaderReader.writeCommonEntityData((AbstractDwgEntity) source, w, v, c);

        DwgLine line = (DwgLine) source;
        Point3D s = line.start();
        Point3D e = line.end();
        if (v.until(DwgVersion.R14)) {
            w.write3BitDouble(s.x(), s.y(), s.z());
            w.write3BitDouble(e.x(), e.y(), e.z());
        } else {
            boolean zAreZero = w.writeShortFormFlag(isZero(s.z()) && isZero(e.z()));
            w.writeRawDouble(s.x());
            w.writeDD(e.x(), s.x());
            w.writeRawDouble(s.y());
            w.writeDD(e.y(), s.y());
            if (!zAreZero) {
                w.writeRawDouble(s.z());
                w.writeDD(e.z(), s.z());
            }
        }
        w.writeBitThickness(line.thickness());
        double[] x = line.extrusion();
        w.writeBitExtrusion(x[0], x[1], x[2]);
    }

    /** +0.0 exactly: the value the short forms stand for. */
    static boolean isZero(double d) {
        return Double.doubleToRawLongBits(d) == 0L;
    }
}
