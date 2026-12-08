package io.dwg.sections.objects;

import io.dwg.core.io.BitWriter;
import io.dwg.core.io.EncodingRecord;
import io.dwg.core.type.DwgHandleRef;
import io.dwg.core.type.Point3D;
import io.dwg.core.version.DwgVersion;
import io.dwg.entities.DwgObject;
import io.dwg.entities.XDataRecord;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Writes the EED of an object (spec chapter 28): the counterpart of the EED part of
 * {@link EntityHeaderReader#readEntityHeader} and of {@link ExtendedDataDecoder}. For each
 * application: BS length, the handle of its APPID, the data; then a BS 0.
 *
 * <p>When the object is written in the version it was read from and an application's stored
 * bytes decode to the records the object now has, those bytes are written as they were: they
 * then also keep what the records do not hold (the code page number of each string).
 */
final class ExtendedDataEncoder {

    private ExtendedDataEncoder() {
    }

    static void write(DwgObject o, BitWriter w, DwgVersion v, ObjectWriteContext c) {
        for (List<XDataRecord> application : applications(c.extendedData != null ? c.extendedData : o.xData())) {
            long appHandle = appHandle(application.get(0), c);
            List<XDataRecord> items = application.subList(1, application.size());
            byte[] data = encode(items, v, c);
            EncodingRecord.Replay replay = w.replay();
            // recorded: BS length, H application, EED_BYTES
            if (replay != null && replay.peekIs(0, EncodingRecord.BS) && replay.peekIs(1, EncodingRecord.H)
                    && replay.peekIs(2, EncodingRecord.EED_BYTES)) {
                byte[] stored = replay.bytes((int) replay.peek(2));
                List<XDataRecord> decoded = new ArrayList<>();
                ExtendedDataDecoder.decode(appHandle, stored, v, c.charset, decoded);
                if (Arrays.equals(encode(decoded.subList(1, decoded.size()), v, c), data)) {
                    data = stored;
                }
            }
            w.writeBitShort(data.length);
            w.writeHandleReference(5, appHandle, 0);
            if (replay != null && replay.nextIs(EncodingRecord.EED_BYTES)) {
                replay.take(EncodingRecord.EED_BYTES);
            }
            w.writeBytes(data);
        }
        w.writeBitShort(0);
    }

    /** The records split at each 1001 (application name). */
    private static List<List<XDataRecord>> applications(List<XDataRecord> records) {
        List<List<XDataRecord>> out = new ArrayList<>();
        for (XDataRecord r : records) {
            if (r.groupCode() == 1001 || out.isEmpty()) {
                out.add(new ArrayList<>());
            }
            out.get(out.size() - 1).add(r);
        }
        return out;
    }

    private static long appHandle(XDataRecord first, ObjectWriteContext c) {
        Object value = first.value();
        if (value instanceof DwgHandleRef) {
            return ((DwgHandleRef) value).rawHandle();
        }
        Long handle = value instanceof String ? c.applications.get(value) : null;
        if (handle == null) {
            throw new IllegalStateException("no APPID for the EED application " + value);
        }
        return handle;
    }

    /** The data items, as {@link ExtendedDataDecoder} reads them. */
    static byte[] encode(List<XDataRecord> items, DwgVersion v, ObjectWriteContext c) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        boolean unicode = v.from(DwgVersion.R2007);
        for (XDataRecord r : items) {
            int code = r.groupCode();
            Object value = r.value();
            if (code == ExtendedDataDecoder.UNREAD) {
                out.write((byte[]) value, 0, ((byte[]) value).length);
                continue;
            }
            out.write(code - 1000);
            switch (code) {
                case 1000: {
                    String s = (String) value;
                    if (unicode) {
                        // an empty string with length 0, as in the R2010+ samples written without a
                        // record (51 more objects identical than with a single NUL, which files
                        // also have: ExtendedDataDecoder reads both as "", the record keeps the form)
                        String stored = s;
                        little(out, stored.length(), 2);
                        byte[] utf16 = stored.getBytes(StandardCharsets.UTF_16LE);
                        out.write(utf16, 0, utf16.length);
                    } else {
                        byte[] bytes = s.getBytes(c.charset);
                        out.write(bytes.length);
                        // spec ch. 28 says only "a 2-byte short"; AutoCAD's files have it with the
                        // high byte first (30 as 00 1E): the samples settled it (R14-R2004)
                        out.write(c.codePage >>> 8);
                        out.write(c.codePage);
                        out.write(bytes, 0, bytes.length);
                    }
                    break;
                }
                case 1002:
                    out.write("{".equals(value) ? 0 : 1);
                    break;
                case 1003:
                case 1005: {
                    long h = ((DwgHandleRef) value).rawHandle();
                    for (int i = 7; i >= 0; i--) {
                        out.write((int) (h >>> (8 * i)));
                    }
                    break;
                }
                case 1004: {
                    byte[] bytes = (byte[]) value;
                    out.write(bytes.length);
                    out.write(bytes, 0, bytes.length);
                    break;
                }
                case 1010: case 1011: case 1012: case 1013: {
                    Point3D p = (Point3D) value;
                    little(out, Double.doubleToRawLongBits(p.x()), 8);
                    little(out, Double.doubleToRawLongBits(p.y()), 8);
                    little(out, Double.doubleToRawLongBits(p.z()), 8);
                    break;
                }
                case 1040: case 1041: case 1042:
                    little(out, Double.doubleToRawLongBits((Double) value), 8);
                    break;
                case 1070:
                    little(out, (Short) value, 2);
                    break;
                case 1071:
                    little(out, (Integer) value, 4);
                    break;
                default:
                    throw new IllegalStateException("EED group code " + code + " cannot be written");
            }
        }
        return out.toByteArray();
    }

    private static void little(ByteArrayOutputStream out, long value, int count) {
        for (int i = 0; i < count; i++) {
            out.write((int) (value >>> (8 * i)));
        }
    }
}
