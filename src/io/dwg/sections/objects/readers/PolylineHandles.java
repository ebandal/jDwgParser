package io.dwg.sections.objects.readers;

import io.dwg.sections.objects.ObjectWriteContext;
import io.dwg.core.io.BitWriter;
import io.dwg.core.io.BitStreamReader;
import io.dwg.core.type.DwgHandleRef;
import io.dwg.core.version.DwgVersion;
import io.dwg.entities.AbstractDwgPolyline;

/**
 * The vertex handles of the old-style POLYLINEs (spec §20.4.16, §20.4.17, §20.4.33, §20.4.34):
 * R13–R2000 first and last VERTEX, R2004+ one VERTEX per owned object, then SEQEND.
 */
final class PolylineHandles {

    private PolylineHandles() {
    }

    /** R2004+: the owned object count at the end of the data. */
    static void readOwnedCount(AbstractDwgPolyline polyline, BitStreamReader r, DwgVersion v) {
        if (v.from(DwgVersion.R2004)) {
            polyline.setOwnedObjectCount(r.readBitLong());
        }
    }

    static void read(AbstractDwgPolyline polyline, BitStreamReader r, DwgVersion v) {
        long self = polyline.handle();
        if (v.from(DwgVersion.R2004)) {
            for (int i = 0; i < polyline.ownedObjectCount(); i++) {
                polyline.addVertexHandle(r.readRef(self));
            }
        } else {
            polyline.setFirstVertexHandle(r.readRef(self));
            polyline.setLastVertexHandle(r.readRef(self));
        }
        polyline.setSeqendHandle(r.readRef(self));
    }

    /** Counterpart of {@link #readOwnedCount}. */
    static void writeOwnedCount(AbstractDwgPolyline polyline, BitWriter w, DwgVersion v) {
        if (v.from(DwgVersion.R2004)) {
            w.writeBitLong(polyline.vertexHandles().size());
        }
    }

    /**
     * Counterpart of {@link #read}, without a record: the R2004+ owned vertices hard owners (3, as in
     * the R2010+ samples), the first and last vertex before R2004 soft pointers (4), the SEQEND a
     * hard owner (3).
     */
    static void write(AbstractDwgPolyline polyline, BitWriter w, DwgVersion v) {
        long self = polyline.handle();
        if (v.from(DwgVersion.R2004)) {
            for (io.dwg.core.type.DwgHandleRef h : polyline.vertexHandles()) {
                w.writeHandleReference(3, h.rawHandle(), self);
            }
        } else {
            java.util.List<io.dwg.core.type.DwgHandleRef> vertices = polyline.vertexHandles();
            w.writeHandleReference(4, vertices.isEmpty() ? handle(polyline.firstVertexHandle())
                    : vertices.get(0).rawHandle(), self);
            w.writeHandleReference(4, vertices.isEmpty() ? handle(polyline.lastVertexHandle())
                    : vertices.get(vertices.size() - 1).rawHandle(), self);
        }
        w.writeHandleReference(3, handle(polyline.seqendHandle()), self);
    }

    private static long handle(io.dwg.core.type.DwgHandleRef ref) {
        return ref == null ? 0 : ref.rawHandle();
    }
}
