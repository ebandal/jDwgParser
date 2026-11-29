package io.dwg.core.util;

/**
 * Compressor for the LZ77 variant of R2007 pages, maps and file headers: the counterpart of
 * {@link Lz77Decompressor}, written from the Open Design Specification for .dwg files, section
 * 5.10 "Decompression" (the opcodes as that class reads them).
 *
 * <p>The specification gives only the format, not which matches a compressor chooses; this one
 * takes, at each position, the longest match among recent positions with the same three bytes
 * (greedy, hash chains). Its output decompresses to the input; it is not the output of the
 * compressor that wrote the sample files.
 *
 * <p>Format written (distance d = how far back the copy starts):
 * <pre>
 *   the first literal run: a literal length opcode (at least 8 literals)
 *   literal length: op 0x00-0x0E for 8-22 literals; 0x0F, then a byte n (23 + n), or 0xFF and
 *                   16-bit values added until one is not 0xFFFF
 *   matches, and the literals after a match in the low 3 bits of its last byte (1-7), or 0 and
 *   then a literal length opcode (8 or more) or the next match:
 *     L 3-14,  d &lt;= 0x200:  (L &lt;&lt; 4 | (d-1) &amp; 15), ((d-1) &gt;&gt; 4) &lt;&lt; 3 | lit
 *     L 3-18,  d &lt;= 0x2000: 0x10 | (L-3), (d-1) &amp; 0xFF, ((d-1) &gt;&gt; 8) &lt;&lt; 3 | lit
 *     L 19-50, d &lt;= 0x1000: (L-19) &amp; 15, (d-1) &amp; 0xFF, ((L-19) &amp; 16) &lt;&lt; 3 | ((d-1) &gt;&gt; 8) &lt;&lt; 3 | lit;
 *                          right after a match the first byte has 0xF0 added (a byte below 0x10 there
 *                          is a literal length)
 *     L 3-255, d &lt;= 0xFFFF: 0x20 | L &amp; 7, d (16 bits), L &amp; 0xF8 | lit
 *   longer matches are written as several matches
 *   literal bytes in the order of the specification's table (§5.10.1), in blocks of 32
 * </pre>
 */
public final class R2007Lz77Compressor {

    private static final int MIN_MATCH = 3;
    private static final int MAX_DISTANCE = 0xFFFF;
    private static final int MAX_LENGTH = 255;
    private static final int HASH_BITS = 15;
    private static final int MAX_CHAIN = 64;
    private static final int FIRST_LITERALS = 8;

    private R2007Lz77Compressor() {
    }

    /** {@code data} compressed; null when it does not get shorter (it is then stored as it is). */
    public static byte[] compress(byte[] data) {
        if (data.length < FIRST_LITERALS + MIN_MATCH) {
            return null;
        }
        int[] head = new int[1 << HASH_BITS];
        java.util.Arrays.fill(head, -1);
        int[] previous = new int[data.length];
        Writer w = new Writer(data);
        int literalStart = 0;
        int pos = 0;
        while (pos < data.length) {
            int length = 0;
            int distance = 0;
            if (pos >= FIRST_LITERALS && pos + MIN_MATCH <= data.length) {
                int candidate = head[hash(data, pos)];
                for (int chain = 0; candidate >= 0 && pos - candidate <= MAX_DISTANCE && chain < MAX_CHAIN; chain++) {
                    int n = 0;
                    int limit = Math.min(data.length - pos, MAX_LENGTH);
                    while (n < limit && data[candidate + n] == data[pos + n]) {
                        n++;
                    }
                    if (n > length) {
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
            w.literals(literalStart, pos - literalStart);
            w.match(length, distance);
            for (int i = 0; i < length; i++) {
                insert(data, pos + i, head, previous);
            }
            pos += length;
            literalStart = pos;
        }
        w.literals(literalStart, data.length - literalStart);
        byte[] out = w.toByteArray();
        return out.length < data.length ? out : null;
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

    /** The opcodes; the literal count after a match goes into the match's last byte once known. */
    private static final class Writer {
        private final byte[] data;
        private byte[] out = new byte[1024];
        private int size;
        private int litAt = -1;              // the last byte of the match just written, or -1
        private boolean afterMatch;          // whether a match was the last thing written

        Writer(byte[] data) {
            this.data = data;
        }

        private void put(int b) {
            if (size == out.length) {
                out = java.util.Arrays.copyOf(out, size * 2);
            }
            out[size++] = (byte) b;
        }

        void literals(int from, int count) {
            if (count == 0) {
                return;
            }
            if (litAt >= 0 && count <= 7) {
                out[litAt] |= count;            // 1-7 literals after a match: in its last byte
            } else {
                literalLength(count);
            }
            litAt = -1;
            // the bytes in the order of §5.10.1: output byte k of a run comes from input index order[k]
            for (int at = 0; at < count; ) {
                int n = Math.min(32, count - at);
                int[] order = Lz77Decompressor.literalOrder(n);
                int base = size;
                for (int k = 0; k < n; k++) {
                    put(0);
                }
                for (int k = 0; k < n; k++) {
                    out[base + order[k]] = data[from + at + k];
                }
                at += n;
            }
            afterMatch = false;
        }

        private void literalLength(int count) {
            if (count <= 0x16) {
                put(count - 8);
                return;
            }
            put(0x0F);
            int r = count - 0x17;
            if (r < 0xFF) {
                put(r);
                return;
            }
            put(0xFF);
            r -= 0xFF;
            while (r >= 0xFFFF) {
                put(0xFF);
                put(0xFF);
                r -= 0xFFFF;
            }
            put(r & 0xFF);
            put(r >> 8);
        }

        void match(int length, int distance) {
            int d = distance - 1;
            if (length <= 14 && d < 0x200) {
                put(length << 4 | (d & 0x0F));
                last((d >> 4) << 3);
            } else if (length <= 18 && d < 0x2000) {
                put(0x10 | (length - 3));
                put(d & 0xFF);
                last((d >> 8) << 3);
            } else if (length >= 19 && length <= 50 && d < 0x1000) {
                int x = length - 19;
                put((afterMatch ? 0xF0 : 0) | (x & 0x0F));
                put(d & 0xFF);
                last((x & 0x10) << 3 | (d >> 8) << 3);
            } else {
                put(0x20 | (length & 7));
                put(distance & 0xFF);
                put(distance >> 8);
                last(length & 0xF8);
            }
            afterMatch = true;
        }

        private void last(int b) {
            litAt = size;
            put(b);
        }

        byte[] toByteArray() {
            return java.util.Arrays.copyOf(out, size);
        }
    }
}
