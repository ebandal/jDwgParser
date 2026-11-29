package io.dwg.sections.objects.readers;

import io.dwg.sections.objects.ObjectWriteContext;
import io.dwg.core.io.BitWriter;
import io.dwg.core.io.BitStreamReader;
import io.dwg.core.version.DwgVersion;
import io.dwg.entities.AbstractDwgPolyline;
import io.dwg.entities.DwgObject;
import io.dwg.entities.DwgObjectType;
import io.dwg.entities.concrete.DwgPolylinePface;
import io.dwg.sections.objects.EntityHeaderReader;
import io.dwg.sections.objects.ObjectReader;

/**
 * POLYLINE_PFACE 엔티티 리더 (타입 0x1D)
 * 면 폴리라인 (얼굴의 집합)
 */
public class PolylinePfaceObjectReader implements ObjectReader {

    @Override
    public int objectType() { return DwgObjectType.POLYLINE_PFACE.typeCode(); }

    @Override
    public void read(DwgObject target, BitStreamReader r, DwgVersion v) throws Exception {
        EntityHeaderReader.readEntityHeader(r, v);
        EntityHeaderReader.readCommonEntityData(r, v);

        DwgPolylinePface polyline = (DwgPolylinePface) target;
        polyline.setNumVertices(r.readBitShort());
        polyline.setNumFaces(r.readBitShort());
        PolylineHandles.readOwnedCount(polyline, r, v);
    }

    @Override
    public void readHandles(DwgObject target, BitStreamReader r, DwgVersion v) throws Exception {
        PolylineHandles.read((AbstractDwgPolyline) target, r, v);
    }

    @Override
    public boolean writes() { return getClass() == PolylinePfaceObjectReader.class; }

    @Override
    public void write(DwgObject source, BitWriter w, DwgVersion v, ObjectWriteContext c) throws Exception {
        EntityHeaderReader.writeEntityStart(source, w, v, c);
        DwgPolylinePface polyline = (DwgPolylinePface) source;
        w.writeBitShort(polyline.numVertices());
        w.writeBitShort(polyline.numFaces());
        PolylineHandles.writeOwnedCount(polyline, w, v);
    }

    @Override
    public void writeHandles(DwgObject source, BitWriter w, DwgVersion v) throws Exception {
        PolylineHandles.write((AbstractDwgPolyline) source, w, v);
    }
}
