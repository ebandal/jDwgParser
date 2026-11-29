package io.dwg.format.r2000;

import java.nio.charset.StandardCharsets;

import io.dwg.core.io.BitStreamReader;
import io.dwg.core.io.BitWriter;
import io.dwg.core.io.ByteBufferBitInput;
import io.dwg.core.util.Crc16;
import io.dwg.core.version.DwgVersion;

/**
 * The second file header of R13–R2000 (spec §26), written from the section locations and the
 * handles of the header variables. Found on the 34 R2000 and 5 R13/R14 samples where the spec's
 * list differs (R13/R14: 5 records, 0–4, and the handles end within a byte: the bits up to it
 * are kept, the CRC follows at the byte; the 8 bytes after the CRC are there in R14 and R2000,
 * not in R13; record 4 is the template's address in 2 files, 0 in the others):
 * <pre>
 *   start sentinel, RL size of what follows up to the end sentinel,
 *   BL location of this header, 6 RC "AC1015", 7 RC as at 0x06 of the file header,
 *   bits of unknown meaning up to record 0 (kept: in 33 files 4 zero bits and 5 bytes, in one
 *   file 36 bits that start with 0100), 6 records: RC number, BL address, BL size
 *   (0 header variables, 1 classes, 2 object map, 3 object free space, 4 always 0 and 0 or 4,
 *   5 AuxHeader), BS 14, 14 handles: RC byte count, RC index, the bytes (big-endian),
 *   RS CRC-16 (seed 0xC0C1, from the size to the CRC), 8 bytes (kept), end sentinel
 * </pre>
 * The handles: 0 HANDSEED, 1–9 the table control objects (block, layer, style, linetype, view,
 * UCS, viewport, application, dimension style), 10 the viewport entity header control, 11 the
 * named objects dictionary, 12 the MLINESTYLE dictionary, 13 the group dictionary.
 */
public final class R2000SecondHeader {

    public static final byte[] START = {(byte) 0xD4, 0x7B, 0x21, (byte) 0xCE, 0x28, (byte) 0x93, (byte) 0x9F,
        (byte) 0xBF, 0x53, 0x24, 0x40, 0x09, 0x12, 0x3C, (byte) 0xAA, 0x01};
    public static final byte[] END = {0x2B, (byte) 0x84, (byte) 0xDE, 0x31, (byte) 0xD7, 0x6C, 0x60, 0x40,
        (byte) 0xAC, (byte) 0xDB, (byte) 0xBF, (byte) 0xF6, (byte) 0xED, (byte) 0xC3, 0x55, (byte) 0xFE};
    private static final int CRC_SEED = 0xC0C1;

    private R2000SecondHeader() {
    }

    /** Reads the values of the second header at {@code at} that are kept in the layout. */
    static void readKept(byte[] file, int at, R2000FileLayout layout) {
        ByteBufferBitInput in = new ByteBufferBitInput(file);
        in.seek((at + 16) * 8L);
        BitStreamReader r = new BitStreamReader(in, DwgVersion.R2000);
        in.readRawLong();                          // size
        r.readBitLong();                           // location
        for (int i = 0; i < 6 + 7; i++) {
            r.readRawChar();
        }
        // the unknown bits end where record 0 begins: RC 0, BL and BL of locator record 0
        long known = in.position();
        long header = R2000FileLayout.le32(file, 0x1A) & 0xFFFFFFFFL;
        long headerSize = R2000FileLayout.le32(file, 0x1E) & 0xFFFFFFFFL;
        int bits = -1;
        for (int k = 0; k <= 128 && bits < 0; k++) {
            in.seek(known + k);
            if (r.readRawChar() == 0 && (r.readBitLong() & 0xFFFFFFFFL) == header
                    && (r.readBitLong() & 0xFFFFFFFFL) == headerSize) {
                bits = k;
            }
        }
        if (bits < 0) {
            throw new IllegalStateException("second header: record 0 not found");
        }
        in.seek(known);
        layout.secondHeaderBits = bits;
        layout.secondHeaderBytes = new byte[(bits + 7) / 8];
        for (int i = 0; i < bits; i++) {
            if (in.readBit()) {
                layout.secondHeaderBytes[i >> 3] |= (byte) (0x80 >>> (i & 7));
            }
        }
        // the records, numbered from 0 (R13/R14: 5, R2000: 6)
        int records = 0;
        while (true) {
            long save = in.position();
            if (r.readRawChar() != records) {
                in.seek(save);
                break;
            }
            long address = r.readBitLong() & 0xFFFFFFFFL;
            long size = r.readBitLong() & 0xFFFFFFFFL;
            if (records == 4) {
                layout.secondHeaderRecord4Address = address;
                layout.secondHeaderRecord4Size = size;
                layout.secondHeaderRecord4IsTemplate = address != 0
                        && address == layout.locator(file, 4)[0] && size == layout.locator(file, 4)[1];
            }
            records++;
        }
        layout.secondHeaderRecords = records;
        int n = r.readBitShort();
        for (int i = 0; i < n; i++) {
            int size = r.readRawChar();
            r.readRawChar();
            for (int j = 0; j < size; j++) {
                r.readRawChar();
            }
        }
        // the bits up to the byte (R13/R14: the handles end within a byte; 0000 or 1111 there), the CRC
        int padding = (int) ((8 - (in.position() & 7)) & 7);
        layout.secondHeaderPadding = padding == 0 ? 0 : in.readBits(padding);
        int crcAt = (int) (in.position() / 8);
        long size = R2000FileLayout.le32(file, at + 16) & 0xFFFFFFFFL;
        int end = (int) (at + 16 + size);
        layout.secondHeaderTail = java.util.Arrays.copyOfRange(file, crcAt + 2, end);
    }

    /**
     * The second header placed at {@code location}. {@code sections}: address and size of
     * records 0, 1, 2, 3 and 5 by record number (record 4 comes from the layout); {@code handles}
     * the 14 handles in their order.
     */
    public static byte[] write(DwgVersion version, long location, long[][] sections, long[] handles,
                               R2000FileLayout layout) {
        BitWriter w = new BitWriter(version);
        w.writeRawLong(0);                         // size, filled in below
        w.writeBitLong(location);
        w.writeBytes(R2000FileParts.versionId(version).getBytes(StandardCharsets.US_ASCII));
        w.writeBytes(layout.headerBytes);
        for (int i = 0; i < layout.secondHeaderBits; i++) {
            w.writeBit((layout.secondHeaderBytes[i >> 3] & (0x80 >>> (i & 7))) != 0);
        }
        for (int i = 0; i < layout.secondHeaderRecords; i++) {
            w.writeRawChar(i);
            if (i == 4 && !(layout.secondHeaderRecord4IsTemplate && sections[4] != null)) {
                w.writeBitLong(layout.secondHeaderRecord4Address);
                w.writeBitLong(layout.secondHeaderRecord4Size);
            } else {
                long[] s = sections[i] == null ? new long[2] : sections[i];
                w.writeBitLong(s[0]);
                w.writeBitLong(s[1]);
            }
        }
        w.writeBitShort(handles.length);
        for (int i = 0; i < handles.length; i++) {
            byte[] h = bigEndian(handles[i]);
            w.writeRawChar(h.length);
            w.writeRawChar(i);
            w.writeBytes(h);
        }
        int padding = (int) ((8 - (w.position() & 7)) & 7);
        if (padding > 0) {
            w.writeBits(layout.secondHeaderPadding, padding);
        }
        byte[] data = w.toByteArray();
        int size = data.length + 2 + layout.secondHeaderTail.length;
        data[0] = (byte) size;
        data[1] = (byte) (size >> 8);
        data[2] = (byte) (size >> 16);
        data[3] = (byte) (size >> 24);
        int crc = Crc16.of(CRC_SEED, data, 0, data.length);
        byte[] out = new byte[16 + size + 16];
        System.arraycopy(START, 0, out, 0, 16);
        System.arraycopy(data, 0, out, 16, data.length);
        out[16 + data.length] = (byte) crc;
        out[17 + data.length] = (byte) (crc >> 8);
        System.arraycopy(layout.secondHeaderTail, 0, out, 18 + data.length, layout.secondHeaderTail.length);
        System.arraycopy(END, 0, out, 16 + size, 16);
        return out;
    }

    /** The bytes of a handle, most significant first, without leading zeros (none for 0). */
    static byte[] bigEndian(long h) {
        int n = 0;
        while (n < 8 && (h >>> (8 * n)) != 0) {
            n++;
        }
        byte[] b = new byte[n];
        for (int i = 0; i < n; i++) {
            b[i] = (byte) (h >>> (8 * (n - 1 - i)));
        }
        return b;
    }
}
