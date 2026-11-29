package io.dwg.sections.objects.readers;

import io.dwg.sections.objects.ObjectWriteContext;
import io.dwg.core.io.BitWriter;
import io.dwg.core.io.BitStreamReader;
import io.dwg.core.type.DwgHandleRef;
import java.util.List;
import io.dwg.core.type.Point3D;
import io.dwg.core.version.DwgVersion;
import io.dwg.entities.DwgObject;
import io.dwg.entities.DwgObjectType;
import io.dwg.entities.concrete.DwgBlockHeader;
import io.dwg.sections.objects.EntityHeaderReader;
import io.dwg.sections.objects.ObjectReader;

/**
 * BLOCK_HEADER (type 49), spec §20.4.52.
 * <pre>
 *   name TV, table record flags, anonymous B, has attdefs B, is xref B, overlaid xref B,
 *   R2000+ loaded B (0 means loaded), R2004+ unless xref or overlaid: owned object count BL,
 *   base point 3BD, xref path TV,
 *   R2000+ insert count: non-zero RCs ended by a 0 RC, description TV,
 *          preview data size BL and that many bytes,
 *   R2007+ insert units BS, explodable B, block scaling RC
 *   handles: (control, reactors, xdictionary,) xref block (null), BLOCK entity,
 *     R13–R2000 unless xref or overlaid: first and last entity,
 *     R2004+ the owned entities, ENDBLK, R2000+ the inserts and the layout
 * </pre>
 * The specification has the owned object count in every R2004+ block. The 2 xref blocks of the
 * samples (R2013, gh44-error.dwg) do not have it: without it their data ends exactly (one
 * insert, no preview, insert units 4, explodable) and their handles too; with it the insert
 * count is read from the base point. This is the same condition as the first and last entity
 * handles of R13–R2000.
 */
public class BlockHeaderObjectReader implements ObjectReader {

    @Override
    public int objectType() { return DwgObjectType.BLOCK_HEADER.typeCode(); }

    @Override
    public boolean readsOwnHeader() { return false; }

    @Override
    public void read(DwgObject target, BitStreamReader r, DwgVersion v) throws Exception {
        DwgBlockHeader block = (DwgBlockHeader) target;
        EntityHeaderReader.readTableRecordName(r, v, block);

        int flags = 0;
        if (r.getInput().readBit()) flags |= 0x01;
        if (r.getInput().readBit()) flags |= 0x02;
        if (r.getInput().readBit()) flags |= 0x04;
        if (r.getInput().readBit()) flags |= 0x08;
        block.setFlags(flags);
        if (v.from(DwgVersion.R2000)) {
            block.setLoaded(!r.getInput().readBit());
        }
        if (v.from(DwgVersion.R2004) && (flags & 0x0C) == 0) {
            block.setOwnedObjectCount(r.readBitLong());
        }
        double[] base = r.read3BitDouble();
        block.setBasePoint(Point3D.of(base[0], base[1], base[2]));
        block.setXrefPath(r.readVariableText());

        if (v.from(DwgVersion.R2000)) {
            // one non-zero RC per insert: the byte itself is kept for writing it again
            int inserts = 0;
            for (int b = r.readRawChar(); b != 0; b = r.readRawChar()) {
                r.keep(b);
                inserts++;
            }
            block.setInsertCount(inserts);
            block.setDescription(r.readVariableText());
            int size = r.count(r.readBitLong(), 8);
            if (size > 0) {
                byte[] preview = new byte[size];
                for (int i = 0; i < size; i++) {
                    preview[i] = (byte) r.readRawChar();
                }
                block.setPreviewData(preview);
            }
        }
        if (v.from(DwgVersion.R2007)) {
            block.setInsertUnits(r.readBitShort());
            block.setExplodable(r.getInput().readBit());
            block.setBlockScaling(r.readRawChar());
        }
    }

    @Override
    public void readHandles(DwgObject target, BitStreamReader r, DwgVersion v) throws Exception {
        DwgBlockHeader block = (DwgBlockHeader) target;
        long self = target.handle();
        block.setXrefBlockHandle(handle(r, self));
        block.setBlockEntityHandle(handle(r, self));
        if (!v.from(DwgVersion.R2004) && !block.isXref() && !block.isXrefOverlay()) {
            block.setFirstEntityHandle(handle(r, self));
            block.setLastEntityHandle(handle(r, self));
        }
        if (v.from(DwgVersion.R2004)) {
            for (int i = 0; i < block.ownedObjectCount(); i++) {
                block.addOwnedEntityHandle(handle(r, self));
            }
        }
        block.setEndBlockHandle(handle(r, self));
        if (v.from(DwgVersion.R2000)) {
            for (int i = 0; i < block.insertCount(); i++) {
                block.addInsertHandle(handle(r, self));
            }
            block.setLayoutHandle(handle(r, self));
        }
    }

    private static DwgHandleRef handle(BitStreamReader r, long self) {
        return r.readRef(self);
    }

    @Override
    public boolean writes() { return getClass() == BlockHeaderObjectReader.class; }

    @Override
    public void write(DwgObject source, BitWriter w, DwgVersion v, ObjectWriteContext c) {
        DwgBlockHeader block = (DwgBlockHeader) source;
        EntityHeaderReader.writeTableRecordName(w, v, block);
        int flags = block.flags();
        w.writeBit((flags & 0x01) != 0);
        w.writeBit((flags & 0x02) != 0);
        w.writeBit((flags & 0x04) != 0);
        w.writeBit((flags & 0x08) != 0);
        if (v.from(DwgVersion.R2000)) {
            w.writeBit(!block.isLoaded());
        }
        if (v.from(DwgVersion.R2004) && (flags & 0x0C) == 0) {
            w.writeBitLong(c.written(block.ownedEntityHandles()).size());
        }
        Point3D base = block.basePoint() == null ? Point3D.of(0, 0, 0) : block.basePoint();
        w.write3BitDouble(base.x(), base.y(), base.z());
        w.writeVariableText(block.xrefPath() == null ? "" : block.xrefPath());
        if (v.from(DwgVersion.R2000)) {
            for (int i = 0; i < block.insertHandles().size(); i++) {
                long b = w.kept(1);
                w.writeRawChar(b != 0 ? (int) b : 1);
            }
            w.writeRawChar(0);
            w.writeVariableText(block.description() == null ? "" : block.description());
            byte[] preview = block.previewData() == null ? new byte[0] : block.previewData();
            w.writeBitLong(preview.length);
            w.writeBytes(preview);
        }
        if (v.from(DwgVersion.R2007)) {
            w.writeBitShort(block.insertUnits());
            w.writeBit(block.isExplodable());
            w.writeRawChar(block.blockScaling());
        }
    }

    /** Codes as in spec §20.4.52 when nothing was recorded. */
    @Override
    public void writeHandles(DwgObject source, BitWriter w, DwgVersion v, ObjectWriteContext c) {
        DwgBlockHeader block = (DwgBlockHeader) source;
        long self = source.handle();
        w.writeHandleReference(5, TextObjectReader.handle(block.xrefBlockHandle()), self);
        w.writeHandleReference(3, TextObjectReader.handle(block.blockEntityHandle()), self);
        if (!v.from(DwgVersion.R2004) && !block.isXref() && !block.isXrefOverlay()) {
            List<DwgHandleRef> owned = c.written(block.ownedEntityHandles());
            w.writeHandleReference(4, owned.isEmpty() ? TextObjectReader.handle(block.firstEntityHandle())
                    : owned.get(0).rawHandle(), self);
            w.writeHandleReference(4, owned.isEmpty() ? TextObjectReader.handle(block.lastEntityHandle())
                    : owned.get(owned.size() - 1).rawHandle(), self);
        }
        if (v.from(DwgVersion.R2004)) {
            for (DwgHandleRef h : c.written(block.ownedEntityHandles())) {
                w.writeHandleReference(3, h.rawHandle(), self);
            }
        }
        w.writeHandleReference(3, TextObjectReader.handle(block.endBlockHandle()), self);
        if (v.from(DwgVersion.R2000)) {
            for (DwgHandleRef h : block.insertHandles()) {
                w.writeHandleReference(4, h.rawHandle(), self);
            }
            w.writeHandleReference(5, TextObjectReader.handle(block.layoutHandle()), self);
        }
    }
}
