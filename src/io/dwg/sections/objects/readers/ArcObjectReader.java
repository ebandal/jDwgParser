package io.dwg.sections.objects.readers;

import io.dwg.sections.objects.ObjectWriteContext;
import io.dwg.core.io.BitWriter;
import io.dwg.core.io.BitStreamReader;
import io.dwg.core.type.Point3D;
import io.dwg.core.version.DwgVersion;
import io.dwg.entities.DwgObject;
import io.dwg.entities.DwgObjectType;
import io.dwg.entities.concrete.DwgArc;
import io.dwg.sections.objects.EntityHeaderReader;
import io.dwg.sections.objects.ObjectReader;

public class ArcObjectReader implements ObjectReader {

    @Override
    public int objectType() { return DwgObjectType.ARC.typeCode(); }

    @Override
    public void read(DwgObject target, BitStreamReader r, DwgVersion v) throws Exception {
        EntityHeaderReader.readEntityHeader(r, v);
        EntityHeaderReader.readCommonEntityData(r, v);

        DwgArc arc = (DwgArc) target;
        double[] center = r.read3BitDouble();
        arc.setCenter(Point3D.of(center[0], center[1], center[2]));
        arc.setRadius(r.readBitDouble());
        arc.setThickness(r.readBitThickness());
        arc.setExtrusion(r.readBitExtrusion());
        arc.setStartAngle(r.readBitDouble());
        arc.setEndAngle(r.readBitDouble());
    }

    @Override
    public boolean writes() { return getClass() == ArcObjectReader.class; }

    @Override
    public void write(DwgObject source, BitWriter w, DwgVersion v, ObjectWriteContext c) throws Exception {
        EntityHeaderReader.writeEntityStart(source, w, v, c);
        DwgArc arc = (DwgArc) source;
        w.write3BitDouble(arc.center());
        w.writeBitDouble(arc.radius());
        w.writeBitThickness(arc.thickness());
        w.writeBitExtrusion(arc.extrusion());
        w.writeBitDouble(arc.startAngle());
        w.writeBitDouble(arc.endAngle());
    }
}
