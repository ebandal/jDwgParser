package io.dwg.format.r2000;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;

import io.dwg.core.util.Crc16;

/**
 * The small parts of an R13–R2000 file that are written from a few values: the file header
 * (§3.2), the object free space of locator record 3 (§21.1) and the template (§22).
 */
public final class R2000FileParts {

    /** The sentinel after the file header's CRC (§3.2.6). */
    static final byte[] FILE_HEADER_SENTINEL = {(byte) 0x95, (byte) 0xA0, 0x4E, 0x28, (byte) 0x99, (byte) 0x82,
        0x1A, (byte) 0xE5, 0x5E, 0x41, (byte) 0xE0, 0x5F, (byte) 0x9D, 0x3A, 0x4D, 0x00};

    private R2000FileParts() {
    }

    /** The size of the file header with {@code records} section-locator records. */
    public static int fileHeaderSize(int records) {
        return 0x19 + 9 * records + 2 + 16;
    }

    /**
     * The file header (§3.2): "AC1015", the 7 bytes of the layout, the image seeker, the
     * application and maintenance versions, the code page, the section-locator records in the
     * layout's order ({@code sections[number]} = address, size), CRC-16 with seed 0 over all of it
     * XORed by the constant for the record count (§3.2.6), the sentinel.
     */
    /** The version id of the file header: AC1012, AC1014 or AC1015. */
    public static String versionId(io.dwg.core.version.DwgVersion v) {
        switch (v) {
            case R13: return "AC1012";
            case R14: return "AC1014";
            case R2000: return "AC1015";
            default: throw new IllegalArgumentException(v + " is not an R13–R2000 version");
        }
    }

    public static byte[] fileHeader(io.dwg.core.version.DwgVersion version, R2000FileLayout layout, long imageSeeker,
                                    int maintenanceVersion, int codePage, long[][] sections) {
        int count = layout.locatorOrder.length;
        byte[] out = new byte[fileHeaderSize(count)];
        ByteBuffer bb = ByteBuffer.wrap(out).order(ByteOrder.LITTLE_ENDIAN);
        System.arraycopy(versionId(version).getBytes(StandardCharsets.US_ASCII), 0, out, 0, 6);
        System.arraycopy(layout.headerBytes, 0, out, 6, 7);
        bb.putInt(0x0D, (int) imageSeeker);
        out[0x11] = (byte) layout.applicationVersion;
        out[0x12] = (byte) maintenanceVersion;
        bb.putShort(0x13, (short) codePage);
        bb.putInt(0x15, count);
        for (int i = 0; i < count; i++) {
            int number = layout.locatorOrder[i];
            long[] s = number < sections.length && sections[number] != null ? sections[number] : new long[2];
            int at = 0x19 + 9 * i;
            out[at] = (byte) number;
            bb.putInt(at + 1, (int) s[0]);
            bb.putInt(at + 5, (int) s[1]);
        }
        int crcAt = 0x19 + 9 * count;
        int crc = Crc16.of(0, out, 0, crcAt) ^ crcXor(count);
        bb.putShort(crcAt, (short) crc);
        System.arraycopy(FILE_HEADER_SENTINEL, 0, out, crcAt + 2, 16);
        return out;
    }

    /** §3.2.6: the value the CRC is XORed with, by the number of records. */
    static int crcXor(int records) {
        switch (records) {
            case 3: return 0xA598;
            case 4: return 0x8101;
            case 5: return 0x3CC4;
            case 6: return 0x8461;
            default: return 0;
        }
    }

    /**
     * Locator record 3, the object free space (§21.1): Int32 0, the object count, TDUPDATE (day
     * and milliseconds), the address of the objects, then the rest as the layout has it (without
     * a layout: the values the spec says the ODA writes). The object count is the layout's when it
     * has one; otherwise {@code objectCount}.
     */
    public static byte[] objectFreeSpace(R2000FileLayout layout, long objectCount, int updateDay, int updateMs,
                                         long objectsAddress) {
        byte[] tail = layout.freeSpaceTail != null ? layout.freeSpaceTail : new byte[] {
            4, 0x32, 0, 0, 0, 0, 0, 0, 0, 0x64, 0, 0, 0, 0, 0, 0, 0, 0, 2, 0, 0, 0, 0, 0, 0,
            (byte) 0xFF, (byte) 0xFF, (byte) 0xFF, (byte) 0xFF, 0, 0, 0, 0};
        byte[] out = new byte[20 + tail.length];
        ByteBuffer bb = ByteBuffer.wrap(out).order(ByteOrder.LITTLE_ENDIAN);
        bb.putInt(0, layout.freeSpaceFirst);
        bb.putInt(4, (int) (layout.freeSpaceObjectCount >= 0 ? layout.freeSpaceObjectCount : objectCount));
        boolean unchanged = layout.headerUpdate != null && layout.freeSpaceUpdate != null
                && layout.headerUpdate[0] == updateDay && layout.headerUpdate[1] == updateMs;
        bb.putInt(8, unchanged ? layout.freeSpaceUpdate[0] : updateDay);
        bb.putInt(12, unchanged ? layout.freeSpaceUpdate[1] : updateMs);
        bb.putInt(16, (int) objectsAddress);
        System.arraycopy(tail, 0, out, 20, tail.length);
        return out;
    }

    /** The template (§22): RS length and the bytes of the description, RS MEASUREMENT. */
    /**
     * The description and MEASUREMENT of a template section (§22): RS length and the
     * description, RS MEASUREMENT. R2007+: the length counts UTF-16 characters (the samples:
     * an R2010 file has 1, a NUL, for no description); trailing NULs are dropped. Null when the
     * bytes are too few.
     */
    public static Object[] readTemplate(byte[] b, io.dwg.core.version.DwgVersion v, java.nio.charset.Charset charset) {
        if (b.length < 4) {
            return null;
        }
        int length = (b[0] & 0xFF) | (b[1] & 0xFF) << 8;
        int bytes = v.usesUnicode() ? 2 * length : length;
        if (2 + bytes + 2 > b.length) {
            return null;
        }
        String d = new String(b, 2, bytes, v.usesUnicode() ? java.nio.charset.StandardCharsets.UTF_16LE : charset);
        if (v.usesUnicode()) {
            int end = d.length();
            while (end > 0 && d.charAt(end - 1) == 0) {
                end--;
            }
            d = d.substring(0, end);
        }
        return new Object[] {d, (b[2 + bytes] & 0xFF) | (b[3 + bytes] & 0xFF) << 8};
    }

    public static byte[] template(byte[] description, int measurement) {
        byte[] d = description == null ? new byte[0] : description;
        byte[] out = new byte[2 + d.length + 2];
        ByteBuffer bb = ByteBuffer.wrap(out).order(ByteOrder.LITTLE_ENDIAN);
        bb.putShort(0, (short) d.length);
        System.arraycopy(d, 0, out, 2, d.length);
        bb.putShort(2 + d.length, (short) measurement);
        return out;
    }
}
