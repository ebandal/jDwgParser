package io.dwg.sections.objects.readers;

import io.dwg.sections.objects.ObjectWriteContext;
import io.dwg.core.io.BitWriter;
import io.dwg.core.io.BitStreamReader;
import io.dwg.core.version.DwgVersion;
import io.dwg.entities.AbstractDwgTableRecord;
import io.dwg.entities.DwgObject;
import io.dwg.entities.DwgObjectType;
import io.dwg.sections.objects.EntityHeaderReader;
import io.dwg.sections.objects.ObjectReader;

/**
 * UCS (type 63), spec §20.4.62: ORIGIN, XDIR, YDIR (3BD), R2000+ ELEVATION BD, ORTHOVIEWTYPE BS,
 * ORTHOTYPE BS, kept in the record's values. Handles: xref block, R2000+ BASEUCS, NAMEDUCS.
 */
public class UcsObjectReader implements ObjectReader {

    @Override
    public int objectType() { return DwgObjectType.UCS.typeCode(); }

    @Override
    public boolean readsOwnHeader() { return false; }

    @Override
    public void read(DwgObject target, BitStreamReader r, DwgVersion v) throws Exception {
        AbstractDwgTableRecord record = (AbstractDwgTableRecord) target;
        EntityHeaderReader.readTableRecordName(r, v, record);
        fields(record, Fields.reading(r, v, target.handle()));
    }

    @Override
    public void readHandles(DwgObject target, BitStreamReader r, DwgVersion v) throws Exception {
        AbstractDwgTableRecord record = (AbstractDwgTableRecord) target;
        record.setXrefBlockHandle(r.readRef(target.handle()));
        handles(record, Fields.reading(r, v, target.handle()));
    }

    @Override
    public boolean writes() { return getClass() == UcsObjectReader.class; }

    @Override
    public void write(DwgObject source, BitWriter w, DwgVersion v, ObjectWriteContext c) {
        AbstractDwgTableRecord record = (AbstractDwgTableRecord) source;
        EntityHeaderReader.writeTableRecordName(w, v, record);
        fields(record, Fields.writing(w, v, source.handle()));
    }

    @Override
    public void writeHandles(DwgObject source, BitWriter w, DwgVersion v) {
        AbstractDwgTableRecord record = (AbstractDwgTableRecord) source;
        w.writeHandleReference(5, TextObjectReader.handle(record.xrefBlockHandle()), source.handle());
        handles(record, Fields.writing(w, v, source.handle()));
    }

    /** The data after the name and the table record flags, both ways. */
    private static void fields(AbstractDwgTableRecord record, Fields.Io io) {
        DwgVersion v = io.v;
        io.fields(record, "ORIGIN 3BD", "XDIR 3BD", "YDIR 3BD");
        if (v.from(DwgVersion.R2000)) {
            io.fields(record, "ELEVATION BD", "ORTHOVIEWTYPE BS", "ORTHOTYPE BS");
        }
    }

    /** The handles after the xref block, both ways (codes when nothing was recorded: not yet checked against a file). */
    private static void handles(AbstractDwgTableRecord record, Fields.Io io) {
        DwgVersion v = io.v;
        if (v.from(DwgVersion.R2000)) {
            io.handles(record, 5, "BASEUCS", "NAMEDUCS");
        }
    }
}
