package io.dwg.sections.objects.readers;

import io.dwg.core.io.BitStreamReader;
import io.dwg.core.io.BitWriter;
import io.dwg.core.version.DwgVersion;
import io.dwg.entities.AbstractDwgTableRecord;
import io.dwg.entities.DwgObject;
import io.dwg.entities.DwgObjectType;
import io.dwg.sections.objects.EntityHeaderReader;
import io.dwg.sections.objects.ObjectReader;
import io.dwg.sections.objects.ObjectWriteContext;

/**
 * VP_ENT_HDR (type 71), spec §20.4.70.
 * <pre>
 *   name TV, table record flags, ON B (the 1 bit of DXF group 70)
 *   handles: (control, reactors, xdictionary,) xref block, VIEWPORT (soft owner),
 *            PREVIOUS header in the chain (hard pointer)
 * </pre>
 */
public class ViewportEntityHeaderObjectReader implements ObjectReader {

    @Override
    public int objectType() { return DwgObjectType.VP_ENT_HDR.typeCode(); }

    @Override
    public boolean readsOwnHeader() { return false; }

    @Override
    public void read(DwgObject target, BitStreamReader r, DwgVersion v) throws Exception {
        AbstractDwgTableRecord record = (AbstractDwgTableRecord) target;
        EntityHeaderReader.readTableRecordName(r, v, record);
        Fields.read(record, r, "ON B");
    }

    @Override
    public void readHandles(DwgObject target, BitStreamReader r, DwgVersion v) throws Exception {
        AbstractDwgTableRecord record = (AbstractDwgTableRecord) target;
        long self = target.handle();
        record.setXrefBlockHandle(r.readRef(self));
        record.setValue("VIEWPORT", r.readRef(self));
        record.setValue("PREVIOUS", r.readRef(self));
    }

    @Override
    public boolean writes() { return getClass() == ViewportEntityHeaderObjectReader.class; }

    @Override
    public void write(DwgObject source, BitWriter w, DwgVersion v, ObjectWriteContext c) {
        AbstractDwgTableRecord record = (AbstractDwgTableRecord) source;
        EntityHeaderReader.writeTableRecordName(w, v, record);
        Fields.write(record, w, v, "ON B");
    }

    @Override
    public void writeHandles(DwgObject source, BitWriter w, DwgVersion v) {
        AbstractDwgTableRecord record = (AbstractDwgTableRecord) source;
        long self = source.handle();
        w.writeHandleReference(5, TextObjectReader.handle(record.xrefBlockHandle()), self);
        w.writeHandleReference(2, Fields.handle(record, "VIEWPORT"), self);
        w.writeHandleReference(5, Fields.handle(record, "PREVIOUS"), self);
    }
}
