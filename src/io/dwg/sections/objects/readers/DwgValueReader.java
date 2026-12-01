package io.dwg.sections.objects.readers;

import io.dwg.sections.objects.ObjectWriteContext;
import io.dwg.core.io.BitWriter;
import io.dwg.core.io.BitStreamReader;
import io.dwg.core.type.Point3D;
import io.dwg.core.version.DwgVersion;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * The value of spec §20.4.99, part of FIELD and of table cells. Read into a map:
 * <pre>
 *   R2007+ FLAGS BL (bit 1: the data is not stored)
 *   TYPE BL; unless bit 1 of FLAGS: DATA by TYPE: 0 unknown BL, 1 long BL, 2 double BD,
 *     4 string (up to R2004 a TV; R2007+ BL size and that many bytes of UTF-16LE text ended by a 0),
 *     8 date (BL size, bytes), 16 point (BL size, 2RD), 32 3D point (BL size, 3RD),
 *     64 object id (a handle in the handle stream, registered as a slot of the object),
 *     512 general (BL size, bytes)
 *   R2007+ UNITS BL, FORMAT TV, VALUESTRING TV
 * </pre>
 * Written into another version: before R2007 the data is always written (0 or empty when the
 * value has none); a value of an older file gets the R2007+ flags of {@link #flagsOf}.
 * The specification gives the string as a TV in every version. In R2007+ it is stored like the
 * other sized types: found bit by bit in the R2007 table of the samples ("test": BL 10, then the
 * 10 bytes of "test" and a 0 in UTF-16LE), and with it all table values of the samples end exactly.
 */
final class DwgValueReader {

    /** Data type of a value that refers to an object; its handle is in the handle stream. */
    static final int OBJECT_ID = 64;

    private DwgValueReader() {
    }

    static Map<String, Object> read(BitStreamReader r, DwgVersion v) {
        Map<String, Object> value = new LinkedHashMap<>();
        int flags = 0;
        if (v.from(DwgVersion.R2007)) {
            flags = r.readBitLong();
            value.put("FLAGS", flags);
        }
        int type = r.readBitLong();
        value.put("TYPE", type);
        if ((flags & 1) == 0) {
            switch (type) {
                case 0:
                case 1:  value.put("DATA", r.readBitLong()); break;
                case 2:  value.put("DATA", r.readBitDouble()); break;
                case 4:
                    if (v.from(DwgVersion.R2007)) {
                        value.put("DATA", unicode(bytes(r, r.readBitLong())));
                    } else {
                        value.put("DATA", r.readVariableText());
                    }
                    break;
                case 8:
                case 512: value.put("DATA", bytes(r, r.readBitLong())); break;
                case 16: {
                    r.keep(r.readBitLong());       // the size
                    double[] p = r.read2RawDouble();
                    value.put("DATA", Point3D.of(p[0], p[1], 0));
                    break;
                }
                case 32: {
                    r.keep(r.readBitLong());       // the size
                    double[] p = r.read3RawDouble();
                    value.put("DATA", Point3D.of(p[0], p[1], p[2]));
                    break;
                }
                case OBJECT_ID: CellStyles.slot(r, value, "DATA"); break;
                default: throw new IllegalStateException("value data type " + type + " is not described");
            }
        }
        if (v.from(DwgVersion.R2007)) {
            value.put("UNITS", r.readBitLong());
            value.put("FORMAT", r.readVariableText());
            value.put("VALUESTRING", r.readVariableText());
        }
        return value;
    }

    /** UTF-16LE bytes, without the terminating 0. */
    private static String unicode(byte[] b) {
        String s = new String(b, java.nio.charset.StandardCharsets.UTF_16LE);
        int end = s.length();
        while (end > 0 && s.charAt(end - 1) == 0) end--;
        return s.substring(0, end);
    }

    private static byte[] bytes(BitStreamReader r, int n) {
        byte[] b = new byte[r.count(n, 8)];
        for (int i = 0; i < n; i++) {
            b[i] = (byte) r.readRawChar();
        }
        return b;
    }

    /**
     * Counterpart of {@link #read}. The R2007+ string is written with a terminating 0, and the
     * sizes of the points as kept (16 and 24 without a record): not yet checked against a file.
     */
    static void write(Map<String, Object> value, BitWriter w, DwgVersion v, ObjectWriteContext c) {
        int type = CellStyles.integer(value, "TYPE");
        int flags = value.containsKey("FLAGS") ? CellStyles.integer(value, "FLAGS") : flagsOf(type);
        if (v.from(DwgVersion.R2007)) {
            w.writeBitLong(flags);
        } else {
            flags = 0;                          // the data is always there before R2007
        }
        w.writeBitLong(type);
        Object data = value.get("DATA");
        if ((flags & 1) == 0) {
            switch (type) {
                case 0:
                case 1:  w.writeBitLong(CellStyles.integer(value, "DATA")); break;
                case 2:  w.writeBitDouble(CellStyles.real(value, "DATA")); break;
                case 4:
                    if (v.from(DwgVersion.R2007)) {
                        byte[] b = (CellStyles.text(value, "DATA") + "\0").getBytes(java.nio.charset.StandardCharsets.UTF_16LE);
                        w.writeBitLong(b.length);
                        w.writeBytes(b);
                    } else {
                        w.writeVariableText(CellStyles.text(value, "DATA"));
                    }
                    break;
                case 8:
                case 512: {
                    byte[] b = data instanceof byte[] ? (byte[]) data : new byte[0];
                    w.writeBitLong(b.length);
                    w.writeBytes(b);
                    break;
                }
                case 16: {
                    w.writeBitLong((int) w.peekKept(1, 16));
                    w.kept(0);
                    Point3D q = data instanceof Point3D ? (Point3D) data : Point3D.of(0, 0, 0);
                    w.write2RawDouble(q.x(), q.y());
                    break;
                }
                case 32: {
                    w.writeBitLong((int) w.peekKept(1, 24));
                    w.kept(0);
                    Point3D q = data instanceof Point3D ? (Point3D) data : Point3D.of(0, 0, 0);
                    w.write3RawDouble(q.x(), q.y(), q.z());
                    break;
                }
                case OBJECT_ID: CellStyles.slot(c, value, "DATA"); break;
                default: throw new IllegalStateException("value data type " + type + " is not described");
            }
        }
        if (v.from(DwgVersion.R2007)) {
            w.writeBitLong(CellStyles.integer(value, "UNITS"));
            w.writeVariableText(CellStyles.text(value, "FORMAT"));
            w.writeVariableText(value.containsKey("VALUESTRING") ? CellStyles.text(value, "VALUESTRING")
                    : type == 4 ? CellStyles.text(value, "DATA") : "");
        }
    }

    /**
     * The R2007+ flags of a value read from an older file, as in the samples' R2007+ copies of
     * such values: 6 for a string (its value string is the string), 7 for type 0 (no data
     * stored), 2 for a double; 0 for the other types (not yet checked against a file).
     */
    private static int flagsOf(int type) {
        switch (type) {
            case 0: return 7;
            case 2: return 2;
            case 4: return 6;
            default: return 0;
        }
    }
}
