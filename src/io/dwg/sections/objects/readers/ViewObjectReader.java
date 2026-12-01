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
 * VIEW (type 61), spec §20.4.60: the fields of the specification's table, in its order, kept in
 * the record's values under these names: HEIGHT, WIDTH, CENTER (2RD), TARGET, VIEWDIR,
 * TWIST, LENS, FRONTCLIP, BACKCLIP, VIEWMODE (4 bits), R2000+ RENDERMODE, R2007+ DEFAULTLIGHTS,
 * LIGHTINGTYPE, BRIGHTNESS, CONTRAST, AMBIENTCOLOR, then PSPACE, R2000+ ASSOCIATEDUCS and, when
 * it is set, UCSORIGIN, UCSXDIR, UCSYDIR, UCSELEVATION, ORTHOTYPE; R2007+ CAMERAPLOTTABLE.
 * Handles: xref block, R2007+ BACKGROUND, VISUALSTYLE, SUN, R2000+ BASEUCS, NAMEDUCS,
 * R2007+ LIVESECTION. The specification lists the two UCS handles for every R2000+ VIEW; in the
 * samples they are there only when the view has an associated UCS (three views have one and end
 * exactly; the one view without one runs past its end when they are read).
 */
public class ViewObjectReader implements ObjectReader {

    @Override
    public int objectType() { return DwgObjectType.VIEW.typeCode(); }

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
    public boolean writes() { return getClass() == ViewObjectReader.class; }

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
        io.fields(record, "HEIGHT BD", "WIDTH BD", "CENTER 2RD", "TARGET 3BD", "VIEWDIR 3BD",
                "TWIST BD", "LENS BD", "FRONTCLIP BD", "BACKCLIP BD", "VIEWMODE X4");
        if (v.from(DwgVersion.R2000)) {
            io.fields(record, "RENDERMODE RC");
        }
        if (v.from(DwgVersion.R2007)) {
            io.fields(record, "DEFAULTLIGHTS B", "LIGHTINGTYPE RC", "BRIGHTNESS BD", "CONTRAST BD",
                    "AMBIENTCOLOR CMC");
        }
        io.fields(record, "PSPACE B");
        if (v.from(DwgVersion.R2000)) {
            io.fields(record, "ASSOCIATEDUCS B");
            if (Boolean.TRUE.equals(record.value("ASSOCIATEDUCS"))) {
                io.fields(record, "UCSORIGIN 3BD", "UCSXDIR 3BD", "UCSYDIR 3BD", "UCSELEVATION BD",
                        "ORTHOTYPE BS");
            }
        }
        if (v.from(DwgVersion.R2007)) {
            io.fields(record, "CAMERAPLOTTABLE B");
        }
    }

    /** The handles after the xref block, both ways (codes when nothing was recorded: not yet checked against a file). */
    private static void handles(AbstractDwgTableRecord record, Fields.Io io) {
        DwgVersion v = io.v;
        if (v.from(DwgVersion.R2007)) {
            // soft pointer, hard pointer, hard owner (§20.4.62), as the R2010+ samples have them
            io.handles(record, 4, "BACKGROUND");
            io.handles(record, 5, "VISUALSTYLE");
            io.handles(record, 3, "SUN");
        }
        if (v.from(DwgVersion.R2000) && Boolean.TRUE.equals(record.value("ASSOCIATEDUCS"))) {
            io.handles(record, 5, "BASEUCS", "NAMEDUCS");
        }
        if (v.from(DwgVersion.R2007)) {
            io.handles(record, 4, "LIVESECTION");
        }
    }
}
