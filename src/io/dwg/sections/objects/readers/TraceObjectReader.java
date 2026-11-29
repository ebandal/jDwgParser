package io.dwg.sections.objects.readers;

import io.dwg.sections.objects.ObjectWriteContext;
import io.dwg.core.io.BitWriter;
import io.dwg.core.io.BitStreamReader;
import io.dwg.core.type.Point3D;
import io.dwg.core.version.DwgVersion;
import io.dwg.entities.DwgObject;
import io.dwg.entities.DwgObjectType;
import io.dwg.entities.concrete.DwgTrace;
import io.dwg.sections.objects.EntityHeaderReader;
import io.dwg.sections.objects.ObjectReader;

/**
 * TRACE 엔티티 리더 (타입 0x20)
 * 4개의 점으로 정의된 선
 */
public class TraceObjectReader implements ObjectReader {

    @Override
    public int objectType() { return DwgObjectType.TRACE.typeCode(); }

    @Override
    public void read(DwgObject target, BitStreamReader r, DwgVersion v) throws Exception {
        EntityHeaderReader.readEntityHeader(r, v);
        EntityHeaderReader.readCommonEntityData(r, v);

        DwgTrace trace = (DwgTrace) target;

        Point3D[] points = new Point3D[4];

        // thickness (BT), elevation (BD), 4 corners (2RD each, absolute, at the elevation)
        trace.setThickness(r.readBitThickness());
        double elevation = r.readBitDouble();
        for (int i = 0; i < 4; i++) {
            double[] p = r.read2RawDouble();
            points[i] = Point3D.of(p[0], p[1], elevation);
        }

        trace.setPoints(points);
        trace.setExtrusion(r.readBitExtrusion());
    }

    @Override
    public boolean writes() { return getClass() == TraceObjectReader.class; }

    @Override
    public void write(DwgObject source, BitWriter w, DwgVersion v, ObjectWriteContext c) throws Exception {
        EntityHeaderReader.writeEntityStart(source, w, v, c);
        DwgTrace trace = (DwgTrace) source;
        Point3D[] points = trace.points();
        w.writeBitThickness(trace.thickness());
        w.writeBitDouble(points[0].z());              // the elevation
        for (Point3D p : points) {
            w.write2RawDouble(p.x(), p.y());
        }
        w.writeBitExtrusion(trace.extrusion());
    }
}
