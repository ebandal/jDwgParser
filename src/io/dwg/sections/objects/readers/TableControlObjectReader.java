package io.dwg.sections.objects.readers;

import io.dwg.core.io.BitStreamReader;
import io.dwg.core.io.BitWriter;
import io.dwg.core.io.ByteBufferBitInput;
import io.dwg.core.type.DwgHandleRef;
import io.dwg.core.version.DwgVersion;
import io.dwg.entities.DwgObject;
import io.dwg.entities.DwgObjectType;
import io.dwg.entities.concrete.DwgTableControl;
import io.dwg.sections.objects.ObjectReader;
import io.dwg.sections.objects.ObjectWriteContext;

/**
 * The table control objects, spec §20.4.51 (BLOCK CONTROL) and the undocumented ones after it.
 * <pre>
 *   entry count BL
 *   handles: (NULL owner, reactors, xdictionary,) the counted records (soft owner), then up to
 *            the end of the object the ones the count leaves out (*MODEL_SPACE and *PAPER_SPACE,
 *            BYLAYER and BYBLOCK: hard owner)
 * </pre>
 */
public class TableControlObjectReader implements ObjectReader {

    /** A handle reference takes at least one byte. */
    private static final int SMALLEST_HANDLE_BITS = 8;

    private final DwgObjectType type;

    public TableControlObjectReader(DwgObjectType type) {
        this.type = type;
    }

    @Override
    public int objectType() { return type.typeCode(); }

    @Override
    public boolean readsOwnHeader() { return false; }

    @Override
    public void read(DwgObject target, BitStreamReader r, DwgVersion v) throws Exception {
        int count = r.count(r.readBitLong(), 8);
        DwgTableControl control = (DwgTableControl) target;
        for (int i = 0; i < count; i++) {
            control.addEntry(null);             // filled by readHandles
        }
        if (hasDefaultCount(v)) {
            control.setDefaultCount(r.readRawChar());
        }
    }

    /**
     * DIMSTYLE_CONTROL of R2000+ has an RC after the entry count that the spec does not list:
     * the number of handles after the counted dimension styles. The samples settled it: in all
     * DIMSTYLE_CONTROL objects of the R2000–R2018 samples it equals the handles found there
     * (0 to 3), and the data then ends where the handle stream begins; R13/R14 have no such byte.
     */
    private boolean hasDefaultCount(DwgVersion v) {
        return type == DwgObjectType.DIMSTYLE_CONTROL && v.from(DwgVersion.R2000);
    }

    @Override
    public void readHandles(DwgObject target, BitStreamReader r, DwgVersion v) throws Exception {
        DwgTableControl control = (DwgTableControl) target;
        for (int i = 0; i < control.entries().size(); i++) {
            control.setEntry(i, r.readRef(target.handle()));
        }
        if (r.getInput() instanceof ByteBufferBitInput) {
            long end = ((ByteBufferBitInput) r.getInput()).limitBit();
            while (r.position() + SMALLEST_HANDLE_BITS <= end) {
                control.addDefault(r.readRef(target.handle()));
            }
        }
    }

    @Override
    public boolean writes() { return getClass() == TableControlObjectReader.class; }

    @Override
    public void write(DwgObject source, BitWriter w, DwgVersion v, ObjectWriteContext c) {
        DwgTableControl control = (DwgTableControl) source;
        w.writeBitLong(control.entries().size());
        if (hasDefaultCount(v)) {
            w.writeRawChar(control.defaults().size());
        }
    }

    /** Codes 2 (soft owner) and 3 (hard owner) when nothing was recorded (spec §20.4.51). */
    @Override
    public void writeHandles(DwgObject source, BitWriter w, DwgVersion v) {
        DwgTableControl control = (DwgTableControl) source;
        for (DwgHandleRef h : control.entries()) {
            w.writeHandleReference(2, TextObjectReader.handle(h), source.handle());
        }
        // the DIMSTYLE control's are hard pointers (all 81 of the R2010+ samples), the others' hard owners
        int code = control.objectType() == io.dwg.entities.DwgObjectType.DIMSTYLE_CONTROL ? 5 : 3;
        for (DwgHandleRef h : control.defaults()) {
            w.writeHandleReference(code, TextObjectReader.handle(h), source.handle());
        }
    }
}
