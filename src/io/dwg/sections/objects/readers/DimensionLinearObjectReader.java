package io.dwg.sections.objects.readers;

import io.dwg.core.type.Point3D;
import io.dwg.core.io.BitWriter;
import io.dwg.core.io.BitStreamReader;
import io.dwg.core.version.DwgVersion;
import io.dwg.entities.AbstractDwgDimension;
import io.dwg.entities.DwgObjectType;

/** DIMENSION_LINEAR, spec §20.4.24: 13, 14, 10 points (3BD), extension line rotation BD, dimension rotation BD. */
public class DimensionLinearObjectReader extends AbstractDimensionReader {

    @Override
    public int objectType() { return DwgObjectType.DIMENSION_LINEAR.typeCode(); }

    @Override
    protected void readTypeFields(AbstractDwgDimension dim, BitStreamReader r, DwgVersion v, double elevation) {
        dim.setPoint13(point(r));
        dim.setPoint14(point(r));
        dim.setPoint10(point(r));
        dim.setExtensionLineRotation(r.readBitDouble());
        dim.setDimensionRotation(r.readBitDouble());
    }

    @Override
    protected void writeTypeFields(AbstractDwgDimension dim, BitWriter w, DwgVersion v, double elevation) {
        point(w, dim.point13());
        point(w, dim.point14());
        point(w, dim.point10());
        w.writeBitDouble(dim.extensionLineRotation());
        w.writeBitDouble(dim.dimensionRotation());
    }
}
