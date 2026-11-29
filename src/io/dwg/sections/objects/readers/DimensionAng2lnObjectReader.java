package io.dwg.sections.objects.readers;

import io.dwg.core.io.BitWriter;
import io.dwg.core.io.BitStreamReader;
import io.dwg.core.type.Point3D;
import io.dwg.core.version.DwgVersion;
import io.dwg.entities.AbstractDwgDimension;
import io.dwg.entities.DwgObjectType;

/** DIMENSION_ANG_2LN, spec §20.4.27: 16 point (2RD), 13, 14, 15, 10 points (3BD). */
public class DimensionAng2lnObjectReader extends AbstractDimensionReader {

    @Override
    public int objectType() { return DwgObjectType.DIMENSION_ANG_2LN.typeCode(); }

    @Override
    protected void readTypeFields(AbstractDwgDimension dim, BitStreamReader r, DwgVersion v, double elevation) {
        double[] p16 = r.read2RawDouble();
        dim.setPoint16(Point3D.of(p16[0], p16[1], elevation));
        dim.setPoint13(point(r));
        dim.setPoint14(point(r));
        dim.setPoint15(point(r));
        dim.setPoint10(point(r));
    }

    @Override
    protected void writeTypeFields(AbstractDwgDimension dim, BitWriter w, DwgVersion v, double elevation) {
        Point3D p16 = orOrigin(dim.point16());
        w.write2RawDouble(p16.x(), p16.y());
        point(w, dim.point13());
        point(w, dim.point14());
        point(w, dim.point15());
        point(w, dim.point10());
    }
}
