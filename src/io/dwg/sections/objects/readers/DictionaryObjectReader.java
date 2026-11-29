package io.dwg.sections.objects.readers;

import io.dwg.sections.objects.ObjectWriteContext;
import io.dwg.core.io.BitWriter;
import io.dwg.core.io.BitStreamReader;
import io.dwg.core.type.DwgHandleRef;
import io.dwg.core.version.DwgVersion;
import io.dwg.entities.DwgObject;
import io.dwg.entities.DwgObjectType;
import io.dwg.entities.concrete.DwgDictionary;
import io.dwg.sections.objects.ObjectReader;

/**
 * DICTIONARY (type 42), spec §20.4.44.
 * <pre>
 *   number of items BL, R14 an unknown RC, R2000+ cloning flag BS and hard owner flag RC,
 *   the item names TV
 *   handles: (parent, reactors, xdictionary,) one item handle per name
 * </pre>
 */
public class DictionaryObjectReader implements ObjectReader {

    @Override
    public int objectType() { return DwgObjectType.DICTIONARY.typeCode(); }

    @Override
    public boolean readsOwnHeader() { return false; }

    @Override
    public void read(DwgObject target, BitStreamReader r, DwgVersion v) throws Exception {
        DwgDictionary dict = (DwgDictionary) target;
        int count = r.readBitLong();
        if (v.from(DwgVersion.R14) && !v.from(DwgVersion.R2000)) {
            r.readRawChar();                       // unknown, always 0
        }
        if (v.from(DwgVersion.R2000)) {
            dict.setDuplicateRecordCloning(r.readBitShort());
            dict.setHardOwner(r.keep(r.readRawChar()) != 0);
        }
        for (int i = 0; i < count; i++) {
            dict.addName(r.readVariableText());
        }
    }

    @Override
    public void readHandles(DwgObject target, BitStreamReader r, DwgVersion v) throws Exception {
        DwgDictionary dict = (DwgDictionary) target;
        for (String name : dict.names()) {
            dict.addEntry(name, r.readRef(target.handle()));
        }
    }

    @Override
    public boolean writes() { return getClass() == DictionaryObjectReader.class; }

    @Override
    public void write(DwgObject source, BitWriter w, DwgVersion v, ObjectWriteContext c) throws Exception {
        DwgDictionary dict = (DwgDictionary) source;
        w.writeBitLong(dict.names().size());
        if (v.from(DwgVersion.R14) && !v.from(DwgVersion.R2000)) {
            w.writeRawChar(0);
        }
        if (v.from(DwgVersion.R2000)) {
            w.writeBitShort(dict.duplicateRecordCloning());
            // the byte as stored while it still says the same (any non-zero byte means hard owner)
            long stored = w.kept(dict.isHardOwner() ? 1 : 0);
            w.writeRawChar((int) ((stored != 0) == dict.isHardOwner() ? stored : dict.isHardOwner() ? 1 : 0));
        }
        for (String name : dict.names()) {
            w.writeVariableText(name);
        }
    }

    @Override
    public void writeHandles(DwgObject source, BitWriter w, DwgVersion v) throws Exception {
        DwgDictionary dict = (DwgDictionary) source;
        int code = dict.isHardOwner() ? 3 : 2;
        for (String name : dict.names()) {
            io.dwg.core.type.DwgHandleRef h = dict.entries().get(name);
            w.writeHandleReference(code, h == null ? 0 : h.rawHandle(), source.handle());
        }
    }
}
