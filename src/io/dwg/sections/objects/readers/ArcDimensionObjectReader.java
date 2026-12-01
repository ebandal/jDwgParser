package io.dwg.sections.objects.readers;

import io.dwg.core.io.BitStreamReader;
import io.dwg.core.io.BitWriter;
import io.dwg.core.version.DwgVersion;
import io.dwg.entities.AbstractDwgDimension;
import io.dwg.entities.DwgObjectType;
import io.dwg.entities.concrete.DwgArcDimension;

/**
 * ARC_DIMENSION (a class), spec §20.4.19: after the common dimension data the points 10, 13, 14,
 * 15 (3BD), is partial B, start and end angle BD, has leader B, the leader points 16, 17 (3BD);
 * handles: the dimension style and the anonymous block, as the other dimensions.
 */
public class ArcDimensionObjectReader extends AbstractDimensionReader {

    @Override
    public int objectType() { return DwgObjectType.ARC_DIMENSION.typeCode(); }

    @Override
    protected void readTypeFields(AbstractDwgDimension dim, BitStreamReader r, DwgVersion v, double elevation) {
        DwgArcDimension a = (DwgArcDimension) dim;
        a.setPoint10(point(r));
        a.setPoint13(point(r));
        a.setPoint14(point(r));
        a.setPoint15(point(r));
        a.setPartial(r.getInput().readBit());
        a.setStartAngle(r.readBitDouble());
        a.setEndAngle(r.readBitDouble());
        a.setLeader(r.getInput().readBit());
        a.setPoint16(point(r));
        a.setPoint17(point(r));
    }

    @Override
    protected void writeTypeFields(AbstractDwgDimension dim, BitWriter w, DwgVersion v, double elevation) {
        DwgArcDimension a = (DwgArcDimension) dim;
        point(w, a.point10());
        point(w, a.point13());
        point(w, a.point14());
        point(w, a.point15());
        w.writeBit(a.isPartial());
        w.writeBitDouble(a.startAngle());
        w.writeBitDouble(a.endAngle());
        w.writeBit(a.hasLeader());
        point(w, a.point16());
        point(w, a.point17());
    }
}
