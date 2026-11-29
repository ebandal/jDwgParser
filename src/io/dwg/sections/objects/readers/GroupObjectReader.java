package io.dwg.sections.objects.readers;

import io.dwg.sections.objects.ObjectWriteContext;
import io.dwg.core.io.BitWriter;
import io.dwg.core.io.BitStreamReader;
import io.dwg.core.type.DwgHandleRef;
import io.dwg.core.version.DwgVersion;
import io.dwg.entities.DwgObject;
import io.dwg.entities.DwgObjectType;
import io.dwg.entities.concrete.DwgGroup;
import io.dwg.sections.objects.ObjectReader;

/**
 * GROUP (type 72), spec §20.4.72: name TV, unnamed BS, selectable BS, number of members BL;
 * handles: (parent, reactors, xdictionary,) one per member.
 */
public class GroupObjectReader implements ObjectReader {
    @Override
    public int objectType() { return DwgObjectType.GROUP.typeCode(); }

    @Override
    public boolean readsOwnHeader() { return false; }

    @Override
    public void read(DwgObject target, BitStreamReader r, DwgVersion v) throws Exception {
        DwgGroup group = (DwgGroup) target;
        group.setGroupName(r.readVariableText());
        // BS flags: any non-zero value means set; the value itself is kept for writing it again
        group.setUnnamed(r.keep(r.readBitShort()) != 0);
        group.setSelectable(r.keep(r.readBitShort()) != 0);
        group.setMemberCount(r.readBitLong());
    }

    @Override
    public void readHandles(DwgObject target, BitStreamReader r, DwgVersion v) throws Exception {
        DwgGroup group = (DwgGroup) target;
        for (int i = 0; i < group.memberCount(); i++) {
            group.addMember(r.readRef(target.handle()));
        }
    }

    @Override
    public boolean writes() { return getClass() == GroupObjectReader.class; }

    @Override
    public void write(DwgObject source, BitWriter w, DwgVersion v, ObjectWriteContext c) {
        DwgGroup group = (DwgGroup) source;
        w.writeVariableText(group.groupName() == null ? "" : group.groupName());
        flag(w, group.isUnnamed());
        flag(w, group.isSelectable());
        w.writeBitLong(group.members().size());
    }

    /** A BS flag: the kept value while it still says the same, else 1 or 0. */
    private static void flag(BitWriter w, boolean set) {
        long kept = w.peekKept(1, set ? 1 : 0);
        w.writeBitShort((kept != 0) == set ? (int) kept : set ? 1 : 0);
        w.kept(0);
    }

    /** Members: hard pointers (spec §20.4.76) when nothing was recorded. */
    @Override
    public void writeHandles(DwgObject source, BitWriter w, DwgVersion v) {
        for (Object member : ((DwgGroup) source).members()) {
            long h = member instanceof DwgHandleRef ? ((DwgHandleRef) member).rawHandle() : 0;
            w.writeHandleReference(5, h, source.handle());
        }
    }
}
