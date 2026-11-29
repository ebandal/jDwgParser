package io.dwg.sections.objects.readers;

import io.dwg.core.io.BitStreamReader;
import io.dwg.core.io.BitWriter;
import io.dwg.core.version.DwgVersion;
import io.dwg.entities.DwgObject;
import io.dwg.entities.DwgObjectType;
import io.dwg.entities.concrete.DwgDictionaryWithDefault;
import io.dwg.sections.objects.ObjectWriteContext;

/**
 * ACDBDICTIONARYWDFLT (a class), spec §20.4.45: a DICTIONARY, and after its entries in the
 * handle stream the default entry (hard pointer).
 */
public class DictionaryWithDefaultObjectReader extends DictionaryObjectReader {

    @Override
    public int objectType() { return DwgObjectType.ACAD_DICTIONARYWDFLT.typeCode(); }

    /**
     * The data is that of an R2000 DICTIONARY in R13/R14 files too (cloning BS and hard owner RC
     * in place of the R14 RC). The samples settled it: with the R13/R14 layout the 4 R13/R14
     * DICTIONARYWDFLT objects of the samples have 58 to 66 bits left; with this one they end
     * exactly and hold the "Normal" entry with the PLACEHOLDER as default, as in R2000.
     */
    @Override
    public void read(DwgObject target, BitStreamReader r, DwgVersion v) throws Exception {
        super.read(target, r, dataVersion(v));
    }

    private static DwgVersion dataVersion(DwgVersion v) {
        return v.from(DwgVersion.R2000) ? v : DwgVersion.R2000;
    }

    @Override
    public void write(DwgObject source, BitWriter w, DwgVersion v, ObjectWriteContext c) throws Exception {
        super.write(source, w, dataVersion(v), c);
    }

    @Override
    public void readHandles(DwgObject target, BitStreamReader r, DwgVersion v) throws Exception {
        super.readHandles(target, r, v);
        ((DwgDictionaryWithDefault) target).setDefaultEntry(r.readRef(target.handle()));
    }

    @Override
    public boolean writes() { return getClass() == DictionaryWithDefaultObjectReader.class; }

    @Override
    public void writeHandles(DwgObject source, BitWriter w, DwgVersion v, ObjectWriteContext c) throws Exception {
        super.writeHandles(source, w, v, c);
        w.writeHandleReference(5, TextObjectReader.handle(((DwgDictionaryWithDefault) source).defaultEntry()), source.handle());
    }
}
