package io.dwg.sections.header;

import io.dwg.core.io.BitStreamReader;
import io.dwg.core.io.ByteBufferBitInput;
import io.dwg.core.io.SectionInputStream;
import io.dwg.core.type.DwgHandleRef;
import io.dwg.core.type.Point2D;
import io.dwg.core.type.Point3D;
import io.dwg.core.util.Crc16;
import io.dwg.core.version.DwgVersion;
import io.dwg.format.common.SectionType;
import io.dwg.sections.AbstractSectionParser;
import io.dwg.sections.objects.readers.Colors;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Arrays;

/**
 * The header variables, spec chapter 9: the start sentinel, the size of the data (RL), the data,
 * its CRC (§2.14.1, from the size on, seed 0xC0C1) and the end sentinel. The variables are read
 * in the order of the specification's list ({@link HeaderVariableTable}).
 * <p>R2007+: like an object (§20.1), the data has three streams; the strings are at the end of
 * the data, then the handles. Found on the samples, where the specification differs:
 * <ul>
 *   <li>The size in bits that locates the handle stream ("R2007 Only") is there in every
 *       R2007+ version.</li>
 *   <li>R2010+: the 4 bytes after the size (the specification: R2010/R2013 when the maintenance
 *       version is above 3, and R2018+) are there in all samples; which form a file has is
 *       taken from where the CRC and the end sentinel are.</li>
 * </ul>
 * Each problem (CRC, a field that cannot be read, streams that do not end where they should) is
 * reported as a {@link io.dwg.api.ReadIssue}; the values read so far are kept.
 */
public class HeaderSectionParser extends AbstractSectionParser<HeaderVariables> {

    private static final byte[] START_SENTINEL = {
        (byte) 0xCF, 0x7B, 0x1F, 0x23, (byte) 0xFD, (byte) 0xDE, 0x38, (byte) 0xA9,
        0x5F, 0x7C, 0x68, (byte) 0xB8, 0x4E, 0x6D, 0x33, 0x5F
    };
    private static final byte[] END_SENTINEL = {
        0x30, (byte) 0x84, (byte) 0xE0, (byte) 0xDC, 0x02, 0x21, (byte) 0xC7, 0x56,
        (byte) 0xA0, (byte) 0x83, (byte) 0x97, 0x47, (byte) 0xB1, (byte) 0x92, (byte) 0xCC, (byte) 0xA0
    };
    private static final int CRC_SEED = 0xC0C1;
    private static final int CEPSNTYPE_BY_HANDLE = 3;

    private io.dwg.core.io.EncodingRecord record;

    /**
     * Notes how the file wrote the values (and the bits after them), for writing the section
     * again byte for byte ({@link #write}). Not part of the API yet.
     */
    public void setRecord(io.dwg.core.io.EncodingRecord record) {
        this.record = record;
    }

    @Override
    public HeaderVariables parse(SectionInputStream stream, DwgVersion version) throws Exception {
        HeaderVariables vars = new HeaderVariables();
        byte[] b = stream.rawBytes();
        if (b.length < 38 || !Arrays.equals(Arrays.copyOf(b, 16), START_SENTINEL)) {
            issues.accept(io.dwg.api.ReadIssue.section("AcDb:Header: no start sentinel"));
            return vars;
        }
        ByteBuffer bb = ByteBuffer.wrap(b).order(ByteOrder.LITTLE_ENDIAN);
        long size = bb.getInt(16) & 0xFFFFFFFFL;
        int dataStart = 20;
        if (version.from(DwgVersion.R2010) && !endsAt(b, dataStart + size) && endsAt(b, dataStart + 4 + size)) {
            dataStart += 4;
        }
        long dataEnd = dataStart + size;
        if (!endsAt(b, dataEnd)) {
            issues.accept(io.dwg.api.ReadIssue.section("AcDb:Header: no end sentinel after the data"));
            dataEnd = Math.min(dataEnd, b.length);
        } else if ((bb.getShort((int) dataEnd) & 0xFFFF) != Crc16.of(CRC_SEED, b, 16, (int) dataEnd - 16)) {
            issues.accept(io.dwg.api.ReadIssue.section("AcDb:Header: CRC does not match"));
        }

        ByteBufferBitInput in = new ByteBufferBitInput(b);
        in.seek(dataStart * 8L);
        in.setLimitBit(dataEnd * 8);
        BitStreamReader r = new BitStreamReader(in, version);
        r.setRecord(record);
        BitStreamReader handles = r;
        ByteBufferBitInput strings = null;
        long handleStart = -1;
        long stringEnd = -1;
        long dataLimit = dataEnd * 8;
        if (version.from(DwgVersion.R2007)) {
            long bits = in.readRawLong() & 0xFFFFFFFFL;
            vars.set("SIZEINBITS", bits);
            handleStart = dataStart * 8L + bits;
            ByteBufferBitInput h = new ByteBufferBitInput(b);
            h.seek(handleStart);
            h.setLimitBit(dataEnd * 8);
            handles = new BitStreamReader(h, version);
            handles.setRecord(record);              // one record: the values in the order they are read
            // the string stream ends before its size and the flag bit, just before the handles
            ByteBufferBitInput s = new ByteBufferBitInput(b);
            s.seek(handleStart - 1);
            dataLimit = handleStart - 1;
            if (s.readBit()) {
                long pos = handleStart - 17;
                s.seek(pos);
                long n = (s.readBits(8) & 0xFF) | ((s.readBits(8) & 0xFF) << 8);
                if ((n & 0x8000) != 0) {
                    pos -= 16;
                    s.seek(pos);
                    long high = (s.readBits(8) & 0xFF) | ((s.readBits(8) & 0xFF) << 8);
                    n = (n & 0x7FFF) | (high << 15);
                }
                s.seek(pos - n);
                s.setLimitBit(pos);
                strings = s;
                stringEnd = pos;
                dataLimit = pos - n;
            }
            r.setStringStream(strings);
        }

        String field = null;
        try {
            for (HeaderVariableTable.Entry e : HeaderVariableTable.ENTRIES) {
                if (!e.presentIn(version) || e.name().equals("SIZEINBITS")) {
                    continue;
                }
                if (e.name().equals("CPSNID")
                        && !Integer.valueOf(CEPSNTYPE_BY_HANDLE).equals(vars.get("CEPSNTYPE"))) {
                    continue;
                }
                field = e.name();
                boolean atEnd = e.type().endsWith("E");
                boolean inHandleStream = e.type().equals("H") || atEnd;
                String type = atEnd ? e.type().substring(0, e.type().length() - 1) : e.type();
                vars.set(e.name(), read(type, inHandleStream ? handles : r));
            }
            field = null;
            checkEnds(version, in.position(), dataLimit, handles.position(), dataEnd, strings, stringEnd);
            if (record != null && version.from(DwgVersion.R2007)) {
                // R2010+ the 4 bytes after the size (0 in all samples; -1: not there), then the bits
                // after the handles up to the end of the data, as they are
                r.keep(dataStart == 24 ? bb.getInt(20) & 0xFFFFFFFFL : -1);
                io.dwg.core.io.BitInput hi = handles.getInput();
                long left = dataEnd * 8 - hi.position();
                r.keep(Math.max(0, left));
                while (left > 0) {
                    int n = (int) Math.min(left, 32);
                    r.keep(hi.readBits(n) & 0xFFFFFFFFL);
                    left -= n;
                }
            } else if (record != null) {
                // the bits after the last variable up to the end of the data, as they are
                long left = dataEnd * 8 - in.position();
                r.keep(left);
                while (left > 0) {
                    int n = (int) Math.min(left, 32);
                    r.keep(in.readBits(n) & 0xFFFFFFFFL);
                    left -= n;
                }
            }
        } catch (io.dwg.core.io.ReadLimits.LimitExceededException limit) {
            throw limit;
        } catch (RuntimeException ex) {
            issues.accept(io.dwg.api.ReadIssue.section("AcDb:Header: cannot read " + field + ": " + ex.getMessage()));
        }
        fillTypedFields(vars);
        return vars;
    }

    private void checkEnds(DwgVersion v, long dataPos, long dataLimit, long handlePos, long dataEnd,
                           ByteBufferBitInput strings, long stringEnd) {
        if (v.from(DwgVersion.R2007)) {
            if (dataPos != dataLimit) {
                issues.accept(io.dwg.api.ReadIssue.section("AcDb:Header: the data stream ends at bit "
                        + dataPos + ", not at " + dataLimit));
            }
            if (strings != null && strings.position() != stringEnd) {
                issues.accept(io.dwg.api.ReadIssue.section("AcDb:Header: the string stream has "
                        + (stringEnd - strings.position()) + " bits left"));
            }
            if (dataEnd * 8 - handlePos >= 8) {
                issues.accept(io.dwg.api.ReadIssue.section("AcDb:Header: the handle stream has "
                        + (dataEnd * 8 - handlePos) + " bits left"));
            }
        } else if (dataEnd * 8 - dataPos >= 8) {
            issues.accept(io.dwg.api.ReadIssue.section("AcDb:Header: the data has "
                    + (dataEnd * 8 - dataPos) + " bits left"));
        }
    }

    private static boolean endsAt(byte[] b, long end) {
        return end >= 0 && end + 18 <= b.length
                && Arrays.equals(Arrays.copyOfRange(b, (int) end + 2, (int) end + 18), END_SENTINEL);
    }

    private static Object read(String type, BitStreamReader r) {
        switch (type) {
            case "B":   return r.getInput().readBit();
            case "BS":  return r.readBitShort();
            case "BL":  return r.readBitLong();
            case "BLL": return r.readBitLongLong();
            case "BD":  return r.readBitDouble();
            case "RC":  return r.readRawChar();
            case "RS":  return r.readRawShort();
            case "RL":  return r.getInput().readRawLong() & 0xFFFFFFFFL;
            case "TV":  return r.readVariableText();
            case "CMC": return Colors.of(r.readCmColor());
            case "2RD": {
                double[] p = r.read2RawDouble();
                return new Point2D(p[0], p[1]);
            }
            case "3BD": {
                double[] p = r.read3BitDouble();
                return Point3D.of(p[0], p[1], p[2]);
            }
            case "H":
            case "HD":  return r.readRef(0);
            default: throw new IllegalStateException("header variable type " + type);
        }
    }

    /**
     * Counterpart of {@link #parse}: the whole section, sentinels included (spec §9: start
     * sentinel, RL size of the data, the data, CRC-16 with seed 0xC0C1 over the size and the
     * data, end sentinel). With {@code replay} the values get the forms the file had, and the
     * bits after the last variable are those of the file; without it, zero bits up to the byte.
     * R2007+: the data as that of an object, see {@link #write2007}.
     */
    public static byte[] write(HeaderVariables vars, DwgVersion version, io.dwg.core.io.EncodingRecord replay,
                               java.nio.charset.Charset charset) {
        if (version.from(DwgVersion.R2007)) {
            return write2007(vars, version, replay, charset);
        }
        io.dwg.core.io.BitWriter w = new io.dwg.core.io.BitWriter(version);
        w.setTextCharset(charset);
        w.setReplay(replay == null ? null : replay.replay());
        for (HeaderVariableTable.Entry e : HeaderVariableTable.ENTRIES) {
            if (!e.presentIn(version) || e.name().equals("SIZEINBITS")) {
                continue;
            }
            if (e.name().equals("CPSNID")
                    && !Integer.valueOf(CEPSNTYPE_BY_HANDLE).equals(vars.get("CEPSNTYPE"))) {
                continue;
            }
            String type = e.type().endsWith("E") ? e.type().substring(0, e.type().length() - 1) : e.type();
            write(e.name(), type, vars.get(e.name()), w, version);
        }
        long left = w.kept((8 - (w.position() & 7)) & 7);
        while (left > 0) {
            int n = (int) Math.min(left, 32);
            w.writeBits((int) w.kept(padding(version, n)), n);
            left -= n;
        }
        byte[] data = w.toByteArray();
        byte[] out = new byte[16 + 4 + data.length + 2 + 16];
        System.arraycopy(START_SENTINEL, 0, out, 0, 16);
        ByteBuffer bb = ByteBuffer.wrap(out).order(ByteOrder.LITTLE_ENDIAN);
        bb.putInt(16, data.length);
        System.arraycopy(data, 0, out, 20, data.length);
        bb.putShort(20 + data.length, (short) Crc16.of(CRC_SEED, out, 16, 4 + data.length));
        System.arraycopy(END_SENTINEL, 0, out, 22 + data.length, 16);
        return out;
    }

    /**
     * The R2007+ section: RL size of the data, R2010+ an RL (0 in all samples), the data: RL size
     * in bits up to the handles, the variables (handles and those marked to be at the end in the
     * handle stream, texts in the string stream), the string stream, the handle stream, the bits
     * up to the byte (as the file had them; zeros otherwise). Then the CRC and the end sentinel.
     */
    private static byte[] write2007(HeaderVariables vars, DwgVersion version, io.dwg.core.io.EncodingRecord record,
                                    java.nio.charset.Charset charset) {
        io.dwg.core.io.EncodingRecord.Replay replay = record == null ? null : record.replay();
        io.dwg.core.io.BitWriter w = new io.dwg.core.io.BitWriter(version);
        io.dwg.core.io.BitWriter h = new io.dwg.core.io.BitWriter(version);
        w.setTextCharset(charset);
        w.setReplay(replay);
        h.setReplay(replay);
        w.writeRawLong(0);                          // the size in bits, filled in below
        w.startStringStream();
        for (HeaderVariableTable.Entry e : HeaderVariableTable.ENTRIES) {
            if (!e.presentIn(version) || e.name().equals("SIZEINBITS")) {
                continue;
            }
            if (e.name().equals("CPSNID")
                    && !Integer.valueOf(CEPSNTYPE_BY_HANDLE).equals(vars.get("CEPSNTYPE"))) {
                continue;
            }
            boolean atEnd = e.type().endsWith("E");
            String type = atEnd ? e.type().substring(0, e.type().length() - 1) : e.type();
            write(e.name(), type, vars.get(e.name()), e.type().equals("H") || atEnd ? h : w, version);
        }
        w.endStringStreamInData();
        long handleStart = w.position();
        w.patchRawLong(0, handleStart);
        w.writeBitsOf(h, h.position());
        long extra = w.kept(version.from(DwgVersion.R2010) ? 0 : -1);
        long left = w.kept((8 - (w.position() & 7)) & 7);
        while (left > 0) {
            int n = (int) Math.min(left, 32);
            w.writeBits((int) w.kept(0), n);
            left -= n;
        }
        byte[] data = w.toByteArray();
        int head = extra >= 0 ? 24 : 20;
        byte[] out = new byte[head + data.length + 2 + 16];
        System.arraycopy(START_SENTINEL, 0, out, 0, 16);
        ByteBuffer bb = ByteBuffer.wrap(out).order(ByteOrder.LITTLE_ENDIAN);
        bb.putInt(16, data.length);
        if (extra >= 0) {
            bb.putInt(20, (int) extra);
        }
        System.arraycopy(data, 0, out, head, data.length);
        bb.putShort(head + data.length, (short) Crc16.of(CRC_SEED, out, 16, head - 16 + data.length));
        System.arraycopy(END_SENTINEL, 0, out, head + data.length + 2, 16);
        return out;
    }

    /**
     * The handle code of a header handle variable when nothing was recorded (spec §9): 0 for
     * HANDSEED, 3 (hard owner) for the table control objects and the named object dictionary, 5
     * for the rest. Every sample, R13 to R2018, has these codes (the samples settled it).
     */
    static int handleCode(String name) {
        if (name.equals("HANDSEED")) {
            return 0;
        }
        return name.endsWith("_CONTROL_OBJECT") || name.equals("DICTIONARY_NAMED_OBJECTS") ? 3 : 5;
    }

    /**
     * The bits after the last variable, up to the byte, when nothing was recorded: R2004 samples
     * (22 of 22) have 5 bits 10101 there; R13-R2000 zeros.
     */
    static long padding(DwgVersion v, int n) {
        return v == DwgVersion.R2004 ? 0x15L >>> Math.max(0, 5 - n) : 0;
    }

    /** Counterpart of {@link #read(String, BitStreamReader)}; handles get {@link #handleCode} when nothing was recorded. */
    private static void write(String name, String type, Object value, io.dwg.core.io.BitWriter w, DwgVersion v) {
        switch (type) {
            case "B":   w.writeBit(Boolean.TRUE.equals(value)); break;
            case "BS":  w.writeBitShort(value == null ? 0 : ((Number) value).intValue()); break;
            case "BL":  w.writeBitLong(value == null ? 0 : ((Number) value).intValue()); break;
            case "BLL": w.writeBitLongLong(value == null ? 0 : ((Number) value).longValue()); break;
            case "BD":  w.writeBitDouble(value == null ? 0.0 : ((Number) value).doubleValue()); break;
            case "RC":  w.writeRawChar(value == null ? 0 : ((Number) value).intValue()); break;
            case "RS":  w.writeRawShort(value == null ? 0 : ((Number) value).intValue()); break;
            case "RL":  w.writeRawLong(value == null ? 0 : ((Number) value).longValue()); break;
            case "TV":  w.writeVariableText(value == null ? "" : value.toString()); break;
            case "CMC": io.dwg.sections.objects.readers.Colors.write((io.dwg.core.type.CmColor) value, w, v); break;
            case "2RD": {
                Point2D p = value instanceof Point2D ? (Point2D) value : new Point2D(0, 0);
                w.write2RawDouble(p.x(), p.y());
                break;
            }
            case "3BD": {
                Point3D p = value instanceof Point3D ? (Point3D) value : Point3D.of(0, 0, 0);
                w.write3BitDouble(p);
                break;
            }
            case "H":
            case "HD":
                w.writeHandleReference(handleCode(name), value instanceof DwgHandleRef ? ((DwgHandleRef) value).rawHandle() : 0, 0);
                break;
            default: throw new IllegalStateException("header variable type " + type);
        }
    }

    /** The names of the header variables of {@code v}, in their order. */
    public static java.util.List<String> names(DwgVersion v) {
        java.util.List<String> names = new java.util.ArrayList<>();
        for (HeaderVariableTable.Entry e : HeaderVariableTable.ENTRIES) {
            if (e.presentIn(v) && !e.name().equals("SIZEINBITS")) {
                names.add(e.name());
            }
        }
        return names;
    }

    /** The values that {@link HeaderVariables} also keeps in fields of their own. */
    private static void fillTypedFields(HeaderVariables vars) {
        Object layer = vars.get("CLAYER");
        if (layer instanceof DwgHandleRef) vars.setCurrentLayer((DwgHandleRef) layer);
        Object dimstyle = vars.get("DIMSTYLE");
        if (dimstyle instanceof DwgHandleRef) vars.setDimstyle((DwgHandleRef) dimstyle);
        Object attmode = vars.get("ATTMODE");
        if (attmode instanceof Integer) vars.setAttmode((Integer) attmode != 0);
        Object blipmode = vars.get("BLIPMODE");
        if (blipmode instanceof Boolean) vars.setBlipmode((Boolean) blipmode);
    }

    @Override
    public String sectionName() {
        return SectionType.HEADER.sectionName();
    }
}
