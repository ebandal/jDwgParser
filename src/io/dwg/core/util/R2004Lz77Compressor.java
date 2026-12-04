package io.dwg.core.util;

/**
 * Compressor for the LZ77 variant of R2004 and later data and system pages: the counterpart of
 * {@link R2004Lz77Decompressor}, written from the Open Design Specification for .dwg files,
 * section 4.7 "Compression" (the opcodes as that class reads them).
 *
 * <p>The specification gives only the format, not which matches a compressor chooses; this one
 * takes, at each position, the longest match it finds among the recent positions with the same
 * three bytes (greedy, hash chains). Its output decompresses to the input, but is not the output
 * of the compressor that wrote the sample files: the writer keeps a page's compressed bytes
 * where the page's data is unchanged.
 *
 * <p>Format written (distance = how far back the copy starts; the stream stores distance - 1):
 * <pre>
 *   first literal run: Literal Length (at least 4 bytes)
 *   then groups of: a match opcode, the literals after it, ended by 0x11
 *   0x40-0xFF  length 3-14, distance up to 0x400: (length + 1) &lt;&lt; 4 | (offset &amp; 3) &lt;&lt; 2 | lit,
 *              then offset &gt;&gt; 2
 *   0x20-0x3F  distance up to 0x4000: 0x20 | (length - 2), or 0x20 and a Long Compression
 *              Offset of length - 0x21; then the Two Byte Offset (offset &lt;&lt; 2 | lit)
 *   0x10-0x1F  distance 0x4000-0xC000: 0x10 | bit 14 of (offset - 0x3FFF) &lt;&lt; 3 | (length - 2),
 *              or with 0 there a Long Compression Offset of length - 9; then the Two Byte
 *              Offset of the low 14 bits; 0x11 and two zero bytes end the stream
 *   literals after a match: 1-3 in the low bits (lit) of the opcode or Two Byte Offset;
 *              more as a Literal Length after it
 * </pre>
 */
public final class R2004Lz77Compressor {

    private static final int MIN_MATCH = 3;
    private static final int MAX_DISTANCE = 0xC000;
    private static final int HASH_BITS = 15;
    private static final int MAX_CHAIN = 64;

    private R2004Lz77Compressor() {
    }

    /** {@code data} compressed; {@code data} must be at least 4 bytes long. */
    public static byte[] compress(byte[] data) {
        if (data.length < 4) {
            throw new IllegalArgumentException("the compressed form needs at least 4 bytes, not " + data.length);
        }
        int[] head = new int[1 << HASH_BITS];
        java.util.Arrays.fill(head, -1);
        int[] previous = new int[data.length];

        int literalStart = 0;
        int pos = 0;
        boolean first = true;
        Writer w = new Writer();
        while (pos < data.length) {
            int length = 0;
            int distance = 0;
            if (!(first && pos < 4) && pos + MIN_MATCH <= data.length) {
                int h = hash(data, pos);
                int candidate = head[h];
                int chain = 0;
                while (candidate >= 0 && pos - candidate <= MAX_DISTANCE && chain++ < MAX_CHAIN) {
                    int n = 0;
                    int limit = data.length - pos;
                    while (n < limit && data[candidate + n] == data[pos + n]) {
                        n++;
                    }
                    if (n > length && encodable(n, pos - candidate)) {
                        length = n;
                        distance = pos - candidate;
                    }
                    candidate = previous[candidate];
                }
            }
            if (length < MIN_MATCH) {
                insert(data, pos, head, previous);
                pos++;
                continue;
            }
            // the literals before the match
            w.literals(data, literalStart, pos - literalStart, first);
            first = false;
            w.match(length, distance);
            for (int i = 0; i < length; i++) {
                insert(data, pos + i, head, previous);
            }
            pos += length;
            literalStart = pos;
        }
        w.literals(data, literalStart, data.length - literalStart, first);
        w.end();
        return w.toByteArray();
    }

    /** Whether a match of {@code length} at {@code distance} can be written. */
    private static boolean encodable(int length, int distance) {
        if (length < MIN_MATCH || distance < 1 || distance > MAX_DISTANCE) {
            return false;
        }
        // 0x10-0x1F: length 3 with bit 14 clear would be 0x11, the end of the stream
        return distance <= 0x4000 || length != 3 || ((distance - 1 - 0x3FFF) & 0x4000) != 0;
    }

    private static int hash(byte[] d, int at) {
        int v = (d[at] & 0xFF) << 16 | (d[at + 1] & 0xFF) << 8 | (d[at + 2] & 0xFF);
        return (v * 0x9E3779B1) >>> (32 - HASH_BITS);
    }

    private static void insert(byte[] d, int at, int[] head, int[] previous) {
        if (at + MIN_MATCH > d.length) {
            return;
        }
        int h = hash(d, at);
        previous[at] = head[h];
        head[h] = at;
    }

    /** The opcodes; the literal count of a match is put into its opcode once known. */
    private static final class Writer {
        private byte[] bytes = new byte[256];
        private int size;
        private int litAt = -1;            // the byte whose low 2 bits take the literal count of the last match

        private void put(int b) {
            if (size == bytes.length) {
                bytes = java.util.Arrays.copyOf(bytes, size * 2);
            }
            bytes[size++] = (byte) b;
        }

        void literals(byte[] data, int from, int count, boolean first) {
            if (first) {
                literalLength(count);
            } else if (count == 0) {
                return;                    // the low bits stay 0 and the next opcode follows
            } else if (count <= 3) {
                bytes[litAt] |= count;
            } else {
                literalLength(count);
            }
            for (int i = 0; i < count; i++) {
                put(data[from + i]);
            }
        }

        /** A Literal Length of {@code count} (at least 4). */
        private void literalLength(int count) {
            if (count <= 0x12) {
                put(count - 3);
                return;
            }
            put(0);
            longValue(count - 3 - 0x0F);
        }

        /** A running total after a 0 byte: 0 adds 0xFF, a non-zero byte adds itself and ends. */
        private void longValue(int r) {
            while (r > 0xFF) {
                put(0);
                r -= 0xFF;
            }
            put(r);
        }

        /** A Long Compression Offset of {@code v} (at least 1). */
        private void longCompressionOffset(int v) {
            if (v <= 0xFF) {
                put(v);
                return;
            }
            put(0);
            longValue(v - 0xFF);
        }

        void match(int length, int distance) {
            int offset = distance - 1;
            if (length <= 14 && offset <= 0x3FF) {
                put((length + 1) << 4 | (offset & 3) << 2);
                litAt = size - 1;
                put(offset >> 2);
                return;
            }
            if (offset <= 0x3FFF) {
                if (length <= 33) {
                    put(0x20 | (length - 2));
                } else {
                    put(0x20);
                    longCompressionOffset(length - 0x21);
                }
            } else {
                int o = offset - 0x3FFF;
                int bit14 = (o >> 14) & 1;
                if (length <= 9) {
                    put(0x10 | bit14 << 3 | (length - 2));
                } else {
                    put(0x10 | bit14 << 3);
                    longCompressionOffset(length - 9);
                }
                offset = o & 0x3FFF;
            }
            put((offset & 0x3F) << 2);
            litAt = size - 1;
            put(offset >> 6);
        }

        /**
         * The end: 0x11 and two zero bytes. Every compressed page of the samples ends so (969 of
         * 969, R2004-R2018): 0x11 is one of the 0x10-0x1F opcodes, which a Two Byte Offset follows.
         */
        void end() {
            put(0x11);
            put(0);
            put(0);
        }

        byte[] toByteArray() {
            return java.util.Arrays.copyOf(bytes, size);
        }
    }
}
