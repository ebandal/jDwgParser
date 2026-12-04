package io.dwg.sections.classes;

import io.dwg.core.io.BitStreamReader;
import io.dwg.core.io.ByteBufferBitInput;
import io.dwg.core.io.SectionInputStream;
import io.dwg.core.version.DwgVersion;
import io.dwg.format.common.SectionType;
import io.dwg.sections.AbstractSectionParser;

import java.nio.charset.Charset;
import java.util.ArrayList;
import java.util.List;

/**
 * AcDb:Classes, spec chapter 10 and §5.8.
 * <pre>
 *   sentinel (16 bytes), RL size of the class data in bytes
 *   R2010/R2013 with maintenance version &gt; 3, and R2018+: RL unknown
 *   R2007+: RL size of the data in bits
 *   R2004+: BS maximum class number, RC 0, RC 0, B true
 *   classes, until the data ends:
 *     BS class number, BS version (R14+: proxy flags), TV application name, TV C++ class name,
 *     TV DXF name, B was a zombie, BS item class id (0x1F2 entities, 0x1F3 objects)
 *     R2004+: BL number of objects, BL DWG version, BL maintenance version, BL unknown, BL unknown
 *   R2007+: the strings are in a string stream at the end of the data, located as in objects
 *   RS CRC, end sentinel
 * </pre>
 * The specification gives the DWG and maintenance versions of a class as BS. Below 256 a BS and
 * a BL are the same bits, and every class of the samples has values below 256 but one: the
 * MLEADERSTYLE class of the R2018 copies AutoCAD saves now (dwg/autocad-saveas, maintenance
 * version 427). Read as a BL all 16 classes of such a file end where the data does; read as a
 * BS the classes after it are garbage. The samples settled it: BL.
 */
public class ClassesSectionParser extends AbstractSectionParser<List<DwgClassDefinition>> {

    static final byte[] START_SENTINEL = {
        (byte)0x8D, (byte)0xA1, (byte)0xC4, (byte)0xB8, (byte)0xC4, (byte)0xA9,
        (byte)0xF8, (byte)0xC5, (byte)0xC0, (byte)0xDC, (byte)0xF4, (byte)0x5F,
        (byte)0xE7, (byte)0xCF, (byte)0xB6, (byte)0x8A
    };

    private static final int ENTITY_CLASS_ID = 0x1F2;
    private static final int SENTINEL_BITS = 16 * 8;

    static final byte[] END_SENTINEL = {
        0x72, 0x5E, 0x3B, 0x47, 0x3B, 0x56, 0x07, 0x3A, 0x3F, 0x23, 0x0B, (byte) 0xA0, 0x18, 0x30, 0x49, 0x75
    };
    private static final int CRC_SEED = 0xC0C1;
    private static final int OBJECT_CLASS_ID = 0x1F3;

    private int maintenanceVersion;
    private Charset textCharset;
    private io.dwg.core.io.EncodingRecord record;

    /** Notes how the file wrote the values, for {@link #write}. Not part of the API yet. */
    public void setRecord(io.dwg.core.io.EncodingRecord record) { this.record = record; }

    /** The maintenance version of the file (file header); it decides one field of R2010/R2013. */
    public void setMaintenanceVersion(int maintenanceVersion) { this.maintenanceVersion = maintenanceVersion; }

    /** The character set of R13–R2004 strings. */
    public void setTextCharset(Charset textCharset) { this.textCharset = textCharset; }

    @Override
    public List<DwgClassDefinition> parse(SectionInputStream stream, DwgVersion version) throws Exception {
        List<DwgClassDefinition> classes = new ArrayList<>();
        byte[] raw = stream.rawBytes();
        ByteBufferBitInput input = new ByteBufferBitInput(raw);
        BitStreamReader r = new BitStreamReader(input, version);
        r.setTextCharset(textCharset);
        r.setRecord(record);

        validateSentinel(r, START_SENTINEL);
        long size = input.readRawLong() & 0xFFFFFFFFL;
        long unknown = -1;
        if (hasUnknownLong(version)) {
            unknown = input.readRawLong() & 0xFFFFFFFFL;
        }
        if (version.from(DwgVersion.R2007)) {
            r.keep(unknown);                       // -1: not there
        }
        long dataStart = r.position();
        long dataEnd = dataStart + size * 8;
        long bitsEnd = -1;
        if (version.from(DwgVersion.R2007)) {
            long bits = input.readRawLong() & 0xFFFFFFFFL;
            dataEnd = dataStart + bits;
            bitsEnd = dataEnd;
            r.setStringStream(stringStream(raw, dataStart, dataEnd));
            dataEnd = stringStreamStart;
        }
        if (dataEnd > (long) raw.length * 8) {
            issues.accept(io.dwg.api.ReadIssue.section("AcDb:Classes: the data size " + size + " is larger than the section"));
            dataEnd = (long) raw.length * 8;
        }
        if (version.from(DwgVersion.R2004)) {
            r.keep(r.readBitShort());              // maximum class number
            r.keep(r.readRawChar());               // 0
            r.keep(r.readRawChar());               // 0
            r.keep(input.readBit() ? 1 : 0);       // true
        }
        while (dataEnd - r.position() >= 8 * 2) {
            classes.add(readClass(r, version));
        }
        if (record != null && version.from(DwgVersion.R2007)) {
            // the bits after the string stream's flag up to the end of the data, as they are
            long left = Math.max(0, dataStart + size * 8 - bitsEnd);
            r.keep(left);
            input.seek(bitsEnd);
            for (; left > 0; left -= Math.min(left, 32)) {
                r.keep(input.readBits((int) Math.min(left, 32)) & 0xFFFFFFFFL);
            }
        } else if (record != null) {
            // the bits after the last class up to the end of the data, as they are
            long left = Math.max(0, dataEnd - r.position());
            r.keep(left);
            for (; left > 0; left -= Math.min(left, 32)) {
                r.keep(input.readBits((int) Math.min(left, 32)) & 0xFFFFFFFFL);
            }
        }
        return classes;
    }

    private boolean hasUnknownLong(DwgVersion v) {
        return v.from(DwgVersion.R2018) || (v.from(DwgVersion.R2010) && maintenanceVersion > 3);
    }

    private long stringStreamStart;

    /**
     * The R2007+ string stream: the last bit of the data says whether there is one; the 16 bits
     * before it give its size in bits (with bit 15 set, another 16 bits before them hold the
     * high part), and the stream ends where that size field begins.
     */
    private ByteBufferBitInput stringStream(byte[] raw, long dataStart, long dataEnd) {
        stringStreamStart = dataEnd;
        ByteBufferBitInput s = new ByteBufferBitInput(raw);
        long pos = dataEnd - 1;
        s.seek(pos);
        if (!s.readBit()) {
            stringStreamStart = pos;
            return null;
        }
        pos -= 16;
        s.seek(pos);
        long bits = (s.readBits(8) & 0xFF) | ((s.readBits(8) & 0xFF) << 8);
        if ((bits & 0x8000) != 0) {
            pos -= 16;
            s.seek(pos);
            long high = (s.readBits(8) & 0xFF) | ((s.readBits(8) & 0xFF) << 8);
            bits = (bits & 0x7FFF) | (high << 15);
        }
        long start = pos - bits;
        if (start < dataStart) {
            stringStreamStart = pos;
            return null;
        }
        stringStreamStart = start;
        s.seek(start);
        return s;
    }

    private static DwgClassDefinition readClass(BitStreamReader r, DwgVersion v) {
        DwgClassDefinition def = new DwgClassDefinition();
        def.setClassNumber(r.readBitShort());
        def.setVersion(r.readBitShort());
        def.setApplicationName(r.readVariableText());
        def.setCppClassName(r.readVariableText());
        def.setDxfRecordName(r.readVariableText());
        def.setWasAZombie(r.getInput().readBit());
        int itemClassId = r.readBitShort();
        def.setAnEntity(itemClassId == ENTITY_CLASS_ID);
        r.keep(itemClassId);                       // other values than 0x1F2 and 0x1F3 are possible
        if (v.from(DwgVersion.R2004)) {
            def.setInstanceCount(r.readBitLong());
            def.setDwgVersion(r.readBitLong());
            def.setMaintenanceVersion(r.readBitLong());
            r.keep(r.readBitLong());               // unknown
            r.keep(r.readBitLong());               // unknown
        }
        return def;
    }

    /**
     * Counterpart of {@link #parse}: the whole section (spec §10.1: start sentinel,
     * RL size of the data, the classes, CRC-16 with seed 0xC0C1 over the size and the data, end
     * sentinel). With {@code replay} the values get the forms the file had. R2004 adds the
     * maximum class number, two RC 0 and a B true before the classes (without a record: the
     * highest class number, 0, 0, true) and, per class, the number of objects, the DWG and
     * maintenance version and two unknown BL (0 without a record: not yet checked against a file).
     * R2007+ (§10.2): an RL after the size (R2010+), the data starts with its size in bits, the
     * texts are in the string stream at its end.
     */
    public static byte[] write(List<DwgClassDefinition> classes, DwgVersion version,
                               io.dwg.core.io.EncodingRecord replay, Charset charset) {
        io.dwg.core.io.BitWriter w = new io.dwg.core.io.BitWriter(version);
        w.setTextCharset(charset);
        w.setReplay(replay == null ? null : replay.replay());
        boolean r2007 = version.from(DwgVersion.R2007);
        // R2007+ (§10.2): the RL after the size; without a record there from R2010 (all R2010+
        // samples have a maintenance version above 3, which the specification ties it to)
        long unknown = r2007 ? w.kept(version.from(DwgVersion.R2010) ? 0 : -1) : -1;
        if (r2007) {
            w.writeRawLong(0);                     // the size in bits, filled in below
            w.startStringStream();
        }
        if (version.from(DwgVersion.R2004)) {
            int max = 0;
            for (DwgClassDefinition def : classes) {
                max = Math.max(max, def.classNumber());
            }
            w.writeBitShort((int) w.peekKept(1, max));
            w.kept(0);
            w.writeRawChar((int) w.kept(0));
            w.writeRawChar((int) w.kept(0));
            w.writeBit(w.kept(1) == 1);
        }
        for (DwgClassDefinition def : classes) {
            w.writeBitShort(def.classNumber());
            w.writeBitShort(def.version());
            w.writeVariableText(text(def.applicationName()));
            w.writeVariableText(text(def.cppClassName()));
            w.writeVariableText(text(def.dxfRecordName()));
            w.writeBit(def.wasAZombie());
            int id = def.isEntity() ? ENTITY_CLASS_ID : OBJECT_CLASS_ID;
            long stored = w.peekKept(1, id);
            w.writeBitShort((stored == ENTITY_CLASS_ID) == def.isEntity() ? (int) stored : id);
            w.kept(0);
            if (version.from(DwgVersion.R2004)) {
                w.writeBitLong(def.instanceCount());
                w.writeBitLong(def.dwgVersion());
                w.writeBitLong(def.maintenanceVersion());
                w.writeBitLong((int) w.peekKept(1, 0));
                w.kept(0);
                w.writeBitLong((int) w.peekKept(1, 0));
                w.kept(0);
            }
        }
        if (r2007) {
            // the strings, their size and flag; the size in bits counts from the data's start
            w.endStringStreamInData();
            w.patchRawLong(0, w.position());
        }
        long left = w.kept((8 - (w.position() & 7)) & 7);
        for (; left > 0; left -= Math.min(left, 32)) {
            int n = (int) Math.min(left, 32);
            w.writeBits((int) w.kept(n == 32 ? -1 : (1L << n) - 1), n);   // without a record: ones, as AutoCAD pads
        }
        byte[] data = w.toByteArray();
        // spec §10.1: R18 and later have 8 unknown bytes after the end sentinel (the ODA writes
        // zeros; so do the 22 R2004 samples)
        int head = unknown >= 0 ? 24 : 20;
        byte[] out = new byte[head + data.length + 2 + 16 + (version.from(DwgVersion.R2004) ? 8 : 0)];
        System.arraycopy(START_SENTINEL, 0, out, 0, 16);
        java.nio.ByteBuffer bb = java.nio.ByteBuffer.wrap(out).order(java.nio.ByteOrder.LITTLE_ENDIAN);
        bb.putInt(16, data.length);
        if (unknown >= 0) {
            bb.putInt(20, (int) unknown);
        }
        System.arraycopy(data, 0, out, head, data.length);
        bb.putShort(head + data.length, (short) io.dwg.core.util.Crc16.of(CRC_SEED, out, 16, head - 16 + data.length));
        System.arraycopy(END_SENTINEL, 0, out, head + data.length + 2, 16);
        return out;
    }

    private static String text(String s) {
        return s == null ? "" : s;
    }

    @Override
    public String sectionName() {
        return SectionType.CLASSES.sectionName();
    }
}
