package io.dwg.sections.objects.readers;

import io.dwg.sections.objects.ObjectWriteContext;
import io.dwg.core.io.BitWriter;
import io.dwg.core.io.BitStreamReader;
import io.dwg.core.type.Point3D;
import io.dwg.core.version.DwgVersion;
import io.dwg.entities.DwgObject;
import io.dwg.entities.DwgObjectType;
import io.dwg.entities.concrete.DwgEllipse;
import io.dwg.sections.objects.EntityHeaderReader;
import io.dwg.sections.objects.ObjectReader;

/**
 * ELLIPSE 엔티티 리더
 * 스펙 §20 ELLIPSE
 */
public class EllipseObjectReader implements ObjectReader {

    @Override
    public int objectType() { return DwgObjectType.ELLIPSE.typeCode(); }

    @Override
    public void read(DwgObject target, BitStreamReader r, DwgVersion v) throws Exception {
        EntityHeaderReader.readEntityHeader(r, v);
        EntityHeaderReader.readCommonEntityData(r, v);

        DwgEllipse ellipse = (DwgEllipse) target;

        // 1. center point (3BD)
        double[] centerData = r.read3BitDouble();
        Point3D center = Point3D.of(centerData[0], centerData[1], centerData[2]);
        ellipse.setCenter(center);

        // 2. majorAxisVec (3BD)
        double[] majorData = r.read3BitDouble();
        Point3D majorAxisVec = Point3D.of(majorData[0], majorData[1], majorData[2]);
        ellipse.setMajorAxisVec(majorAxisVec);

        // 3. extrusion (3BD)
        double[] extrusion = r.read3BitDouble();
        ellipse.setExtrusion(extrusion);

        // 4. axisRatio (BD)
        double axisRatio = r.readBitDouble();
        ellipse.setAxisRatio(axisRatio);

        // 5. startParam (BD)
        double startParam = r.readBitDouble();
        ellipse.setStartParam(startParam);

        // 6. endParam (BD)
        double endParam = r.readBitDouble();
        ellipse.setEndParam(endParam);
    }

    @Override
    public boolean writes() { return getClass() == EllipseObjectReader.class; }

    @Override
    public void write(DwgObject source, BitWriter w, DwgVersion v, ObjectWriteContext c) throws Exception {
        EntityHeaderReader.writeEntityStart(source, w, v, c);
        DwgEllipse ellipse = (DwgEllipse) source;
        w.write3BitDouble(ellipse.center());
        w.write3BitDouble(ellipse.majorAxisVec());
        double[] x = ellipse.extrusion();
        w.write3BitDouble(x[0], x[1], x[2]);
        w.writeBitDouble(ellipse.axisRatio());
        w.writeBitDouble(ellipse.startParam());
        w.writeBitDouble(ellipse.endParam());
    }
}
