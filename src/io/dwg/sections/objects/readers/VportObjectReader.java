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
 * VPORT (type 65), spec §20.4.64: the fields of the specification's table, in its order, kept in
 * the record's values: HEIGHT, ASPECT (times the height, as stored), CENTER (2RD), TARGET,
 * VIEWDIR, TWIST, LENS, FRONTCLIP, BACKCLIP, VIEWMODE (4 bits), R2000+ RENDERMODE, R2007+
 * DEFAULTLIGHTS, LIGHTINGTYPE, BRIGHTNESS, CONTRAST, AMBIENTCOLOR, then LOWERLEFT, UPPERRIGHT,
 * UCSFOLLOW, CIRCLEZOOM, FASTZOOM, UCSICON (2 bits), GRID, GRIDSPACING, SNAP, SNAPSTYLE,
 * SNAPISOPAIR, SNAPROTATION, SNAPBASE, SNAPSPACING, R2000+ an unknown B, UCSPERVIEWPORT,
 * UCSORIGIN, UCSXDIR, UCSYDIR, UCSELEVATION, UCSORTHOTYPE, R2007+ GRIDFLAGS, GRIDMAJOR.
 * Handles: xref block, R2007+ BACKGROUND, VISUALSTYLE, SUN, R2000+ NAMEDUCS, BASEUCS.
 */
public class VportObjectReader implements ObjectReader {

    @Override
    public int objectType() { return DwgObjectType.VPORT.typeCode(); }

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
    public boolean writes() { return getClass() == VportObjectReader.class; }

    @Override
    public void write(DwgObject source, BitWriter w, DwgVersion v, ObjectWriteContext c) {
        AbstractDwgTableRecord record = (AbstractDwgTableRecord) source;
        EntityHeaderReader.writeTableRecordName(w, v, record);
        fields(record, Fields.writing(w, v, source.handle()));
    }

    @Override
    public void writeHandles(DwgObject source, BitWriter w, DwgVersion v) {
        writeHandles(source, w, v, null);
    }

    /**
     * A viewport of a version without visual styles (before R2007) gets "2dWireframe", as 16 of
     * the 17 viewports of AutoCAD's R2007 copies of the R2004 samples have it.
     */
    @Override
    public void writeHandles(DwgObject source, BitWriter w, DwgVersion v, ObjectWriteContext c) {
        AbstractDwgTableRecord record = (AbstractDwgTableRecord) source;
        w.writeHandleReference(5, TextObjectReader.handle(record.xrefBlockHandle()), source.handle());
        if (v.from(DwgVersion.R2007) && record.value("VISUALSTYLE") == null && c != null) {
            long self = source.handle();
            w.writeHandleReference(4, Fields.handle(record, "BACKGROUND"), self);
            w.writeHandleReference(5, c.namedObject("ACAD_VISUALSTYLE", "2dWireframe"), self);
            w.writeHandleReference(3, Fields.handle(record, "SUN"), self);
            Fields.writing(w, v, self).handles(record, 5, "NAMEDUCS", "BASEUCS");
            return;
        }
        handles(record, Fields.writing(w, v, source.handle()));
    }

    /** The data after the name and the table record flags, both ways. */
    private static void fields(AbstractDwgTableRecord record, Fields.Io io) {
        DwgVersion v = io.v;
        io.fields(record, "HEIGHT BD", "ASPECT BD", "CENTER 2RD", "TARGET 3BD", "VIEWDIR 3BD",
                "TWIST BD", "LENS BD", "FRONTCLIP BD", "BACKCLIP BD", "VIEWMODE X4");
        if (v.from(DwgVersion.R2000)) {
            io.fields(record, "RENDERMODE RC");
        }
        if (v.from(DwgVersion.R2007)) {
            io.fields(record, "DEFAULTLIGHTS B", "LIGHTINGTYPE RC", "BRIGHTNESS BD", "CONTRAST BD",
                    "AMBIENTCOLOR CMC");
        }
        io.fields(record, "LOWERLEFT 2RD", "UPPERRIGHT 2RD", "UCSFOLLOW B", "CIRCLEZOOM BS",
                "FASTZOOM B", "UCSICON X2", "GRID B", "GRIDSPACING 2RD", "SNAP B", "SNAPSTYLE B",
                "SNAPISOPAIR BS", "SNAPROTATION BD", "SNAPBASE 2RD", "SNAPSPACING 2RD");
        if (v.from(DwgVersion.R2000)) {
            io.keptBit();                          // unknown
            io.fields(record, "UCSPERVIEWPORT B", "UCSORIGIN 3BD", "UCSXDIR 3BD", "UCSYDIR 3BD",
                    "UCSELEVATION BD", "UCSORTHOTYPE BS");
        }
        if (v.from(DwgVersion.R2007)) {
            io.fields(record, "GRIDFLAGS BS", "GRIDMAJOR BS");
        }
    }

    /** The handles after the xref block, both ways (codes when nothing was recorded: not yet checked against a file). */
    private static void handles(AbstractDwgTableRecord record, Fields.Io io) {
        DwgVersion v = io.v;
        if (v.from(DwgVersion.R2007)) {
            // soft pointer, hard pointer, hard owner (§20.4.64), as the R2010+ samples have them
            io.handles(record, 4, "BACKGROUND");
            io.handles(record, 5, "VISUALSTYLE");
            io.handles(record, 3, "SUN");
        }
        if (v.from(DwgVersion.R2000)) {
            io.handles(record, 5, "NAMEDUCS", "BASEUCS");
        }
    }
}
