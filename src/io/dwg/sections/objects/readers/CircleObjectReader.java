package io.dwg.sections.objects.readers;

import io.dwg.sections.objects.ObjectWriteContext;
import io.dwg.core.io.BitWriter;
import io.dwg.core.io.BitStreamReader;
import io.dwg.core.type.Point3D;
import io.dwg.core.version.DwgVersion;
import io.dwg.entities.DwgObject;
import io.dwg.entities.DwgObjectType;
import io.dwg.entities.concrete.DwgCircle;
import io.dwg.sections.objects.EntityHeaderReader;
import io.dwg.sections.objects.ObjectReader;

public class CircleObjectReader implements ObjectReader {

    @Override
    public int objectType() { return DwgObjectType.CIRCLE.typeCode(); }

    @Override
    public void read(DwgObject target, BitStreamReader r, DwgVersion v) throws Exception {
        EntityHeaderReader.readEntityHeader(r, v);
        EntityHeaderReader.readCommonEntityData(r, v);

        DwgCircle circle = (DwgCircle) target;
        double[] center = r.read3BitDouble();
        circle.setCenter(Point3D.of(center[0], center[1], center[2]));
        circle.setRadius(r.readBitDouble());
        circle.setThickness(r.readBitThickness());
        circle.setExtrusion(r.readBitExtrusion());
    }

    @Override
    public boolean writes() { return getClass() == CircleObjectReader.class; }

    @Override
    public void write(DwgObject source, BitWriter w, DwgVersion v, ObjectWriteContext c) throws Exception {
        EntityHeaderReader.writeEntityStart(source, w, v, c);
        DwgCircle circle = (DwgCircle) source;
        w.write3BitDouble(circle.center());
        w.writeBitDouble(circle.radius());
        w.writeBitThickness(circle.thickness());
        w.writeBitExtrusion(circle.extrusion());
    }
}
