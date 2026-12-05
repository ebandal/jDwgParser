package io.dwg.sections.objects.readers;

import io.dwg.sections.objects.ObjectWriteContext;
import io.dwg.core.io.BitWriter;
import io.dwg.core.io.BitStreamReader;
import io.dwg.core.type.Point3D;
import io.dwg.core.version.DwgVersion;
import io.dwg.entities.DwgObject;
import io.dwg.entities.DwgObjectType;
import io.dwg.entities.concrete.DwgOle2frame;
import io.dwg.sections.objects.EntityHeaderReader;
import io.dwg.sections.objects.ObjectReader;

/**
 * OLE2FRAME (a class), spec §20.4.88: flags BS, R2000+ mode BS, data length BL, the OLE data,
 * R2000+ an unknown RC.
 */
public class Ole2frameObjectReader implements ObjectReader {
    @Override
    public int objectType() { return DwgObjectType.OLE2FRAME.typeCode(); }

    @Override
    public void read(DwgObject target, BitStreamReader r, DwgVersion v) throws Exception {
        EntityHeaderReader.readEntityHeader(r, v);
        EntityHeaderReader.readCommonEntityData(r, v);
        DwgOle2frame ole = (DwgOle2frame) target;
        ole.setFlags(r.readBitShort());
        if (v.from(DwgVersion.R2000)) {
            ole.setMode(r.readBitShort());
        }
        int length = r.readBitLong();
        if (length < 0) {
            throw new IllegalStateException("negative OLE data length " + length);
        }
        byte[] data = new byte[length];
        for (int i = 0; i < length; i++) {
            data[i] = (byte) r.readRawChar();
        }
        ole.setOleData(data);
        if (v.from(DwgVersion.R2000)) {
            ole.setTrailingByte(r.readRawChar());  // unknown
        }
    }

    @Override
    public boolean writes() { return getClass() == Ole2frameObjectReader.class; }

    @Override
    public void write(DwgObject source, BitWriter w, DwgVersion v, ObjectWriteContext c) {
        EntityHeaderReader.writeEntityStart(source, w, v, c);
        DwgOle2frame ole = (DwgOle2frame) source;
        w.writeBitShort(ole.flags());
        if (v.from(DwgVersion.R2000)) {
            w.writeBitShort(ole.mode());
        }
        byte[] data = ole.oleData() == null ? new byte[0] : ole.oleData();
        w.writeBitLong(data.length);
        w.writeBytes(data);
        if (v.from(DwgVersion.R2000)) {
            // as read; for a frame not read from a file 1, as the frame of the samples has it (TS1.dwg,
            // and AutoCAD's copies of it in R2007-R2018; its R2004 copy has 2): not yet checked against other files
            w.writeRawChar(ole.trailingByte());
        }
    }
}
