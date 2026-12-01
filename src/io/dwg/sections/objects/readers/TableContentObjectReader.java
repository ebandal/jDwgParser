package io.dwg.sections.objects.readers;

import io.dwg.core.io.BitStreamReader;
import io.dwg.core.io.BitWriter;
import io.dwg.core.version.DwgVersion;
import io.dwg.entities.DwgObject;
import io.dwg.entities.DwgObjectType;
import io.dwg.entities.concrete.DwgTableContent;
import io.dwg.sections.objects.ObjectReader;
import io.dwg.sections.objects.ObjectWriteContext;

/**
 * TABLECONTENT (a class), spec §20.4.97: after the common object data, the table content as in an
 * R2010+ ACAD_TABLE ({@link TableObjectReader#readTableContent}); handles: those of its fields, in
 * order.
 */
public class TableContentObjectReader implements ObjectReader {

    @Override
    public int objectType() { return DwgObjectType.TABLECONTENT.typeCode(); }

    @Override
    public boolean readsOwnHeader() { return false; }

    @Override
    public void read(DwgObject target, BitStreamReader r, DwgVersion v) throws Exception {
        // into the object's values themselves: the handle slots fill them later
        TableObjectReader.readTableContent(TableObjectReader.mapOf((DwgTableContent) target), r, v, null);
    }

    @Override
    public void readHandles(DwgObject target, BitStreamReader r, DwgVersion v) throws Exception {
        CellStyles.readHandleSlots(r, target.handle());
    }

    @Override
    public boolean writes() { return getClass() == TableContentObjectReader.class; }

    @Override
    public void write(DwgObject source, BitWriter w, DwgVersion v, ObjectWriteContext c) {
        TableObjectReader.writeTableContent(((DwgTableContent) source).values(), w, v, c);
    }

    @Override
    public void writeHandles(DwgObject source, BitWriter w, DwgVersion v, ObjectWriteContext c) {
        CellStyles.writeHandleSlots(w, c, source.handle());
    }
}
