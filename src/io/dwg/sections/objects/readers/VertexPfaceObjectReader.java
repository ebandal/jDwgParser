package io.dwg.sections.objects.readers;

import io.dwg.sections.objects.ObjectWriteContext;
import io.dwg.core.io.BitWriter;
import io.dwg.core.io.BitStreamReader;
import io.dwg.core.type.Point3D;
import io.dwg.core.version.DwgVersion;
import io.dwg.entities.DwgObject;
import io.dwg.entities.DwgObjectType;
import io.dwg.entities.concrete.DwgVertexPface;
import io.dwg.sections.objects.EntityHeaderReader;
import io.dwg.sections.objects.ObjectReader;

/**
 * VERTEX_PFACE 엔티티 리더 (타입 0x0D)
 * 면 폴리라인의 꼭지점
 */
public class VertexPfaceObjectReader implements ObjectReader {

    @Override
    public int objectType() { return DwgObjectType.VERTEX_PFACE.typeCode(); }

    @Override
    public void read(DwgObject target, BitStreamReader r, DwgVersion v) throws Exception {
        EntityHeaderReader.readEntityHeader(r, v);
        EntityHeaderReader.readCommonEntityData(r, v);

        DwgVertexPface vertex = (DwgVertexPface) target;
        vertex.setFlags(r.getInput().readBits(8));      // flags (RC)
        double[] loc = r.read3BitDouble();              // point (3BD)
        vertex.setLocation(Point3D.of(loc[0], loc[1], loc[2]));
    }

    @Override
    public boolean writes() { return getClass() == VertexPfaceObjectReader.class; }

    @Override
    public void write(DwgObject source, BitWriter w, DwgVersion v, ObjectWriteContext c) throws Exception {
        EntityHeaderReader.writeEntityStart(source, w, v, c);
        DwgVertexPface vertex = (DwgVertexPface) source;
        w.writeRawChar(vertex.flags());
        w.write3BitDouble(vertex.location());
    }
}
