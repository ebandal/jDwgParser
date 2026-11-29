package io.dwg.core.util;

/**
 * The checks of R2007 files, written from the Open Design Specification for .dwg files: the
 * 64-bit CRCs of section 5.12 (normal, ECMA-182, and mirrored), the seed updates of 5.12 and the
 * 32-bit data page checksum of 5.4.1.
 *
 * <p>The tables are made from their polynomials: the normal one (most significant bit first)
 * from 0x42F0E1EBA9EA3693, its second value; the mirrored one (least significant bit first)
 * from 0x95AC9329AC4BC9B5, its value 128, which is not the normal polynomial reversed. They
 * equal the 2 × 256 values the specification lists. The bytes are taken in the order of the specification's
 * tables: in blocks of 8, each block as its bytes 6, 7, 4, 5, 2, 3, 0, 1 for the checksum and
 * as 4..7 then 0..3 (each half 2, 3, 0, 1) for the CRCs; a remainder as the tables give it.
 */
public final class R2007Crc {

    private static final long POLYNOMIAL = 0x42F0E1EBA9EA3693L;
    private static final long MIRRORED_POLYNOMIAL = 0x95AC9329AC4BC9B5L;
    private static final long[] NORMAL = new long[256];
    private static final long[] MIRRORED = new long[256];

    static {
        long reversed = MIRRORED_POLYNOMIAL;
        for (int i = 0; i < 256; i++) {
            long n = (long) i << 56;
            long m = i;
            for (int k = 0; k < 8; k++) {
                n = (n & 0x8000000000000000L) != 0 ? (n << 1) ^ POLYNOMIAL : n << 1;
                m = (m & 1) != 0 ? (m >>> 1) ^ reversed : m >>> 1;
            }
            NORMAL[i] = n;
            MIRRORED[i] = m;
        }
    }

    private R2007Crc() {
    }

    /** The table of the normal CRC, for checking it against the specification. */
    static long normalTable(int i) { return NORMAL[i]; }

    /** The table of the mirrored CRC. */
    static long mirroredTable(int i) { return MIRRORED[i]; }

    /** UpdateSeed1 of §5.12. */
    public static long updateSeed1(long seed, long length) {
        seed = (seed + length) * 0x343FDL + 0x269EC3L;
        seed |= seed * (0x343FDL << 32) + (0x269EC3L << 32);
        return ~seed;
    }

    /** UpdateSeed2 of §5.12. */
    public static long updateSeed2(long seed, long length) {
        seed = (seed + length) * 0x343FDL + 0x269EC3L;
        seed = seed * ((1L << 32) + 0x343FDL) + (length + 0x269EC3L);
        return ~seed;
    }

    /** The normal CRC (§5.12.1) of {@code length} bytes from {@code at}, started with {@code seed}; inverted at the end. */
    public static long normal(long seed, byte[] b, int at, int length) {
        return ~crc(seed, b, at, length, false);
    }

    /** The mirrored CRC (§5.12.2), not inverted. */
    public static long mirrored(long seed, byte[] b, int at, int length) {
        return crc(seed, b, at, length, true);
    }

    private static long crc(long crc, byte[] b, int at, int length, boolean mirrored) {
        int end = at + length;
        int p = at;
        for (; p + 8 <= end; p += 8) {
            crc = block(crc, b, p, 8, mirrored);
        }
        return block(crc, b, p, end - p, mirrored);
    }

    /** One block of 1–8 bytes, in the order of the specification's table of §5.12. */
    private static long block(long crc, byte[] b, int p, int n, boolean m) {
        switch (n) {
            case 0: return crc;
            case 1: return one(crc, b[p], m);
            case 2: return one(one(crc, b[p], m), b[p + 1], m);
            case 3: return block(block(crc, b, p, 2, m), b, p + 2, 1, m);
            case 4: return block(block(crc, b, p + 2, 2, m), b, p, 2, m);
            case 5: return block(block(crc, b, p, 4, m), b, p + 4, 1, m);
            case 6: return block(block(crc, b, p, 4, m), b, p + 4, 2, m);
            case 7: return block(block(crc, b, p, 4, m), b, p + 4, 3, m);
            default: return block(block(crc, b, p + 4, 4, m), b, p, 4, m);
        }
    }

    private static long one(long crc, byte value, boolean mirrored) {
        int v = value & 0xFF;
        return mirrored ? MIRRORED[(int) ((crc ^ v) & 0xFF)] ^ (crc >>> 8)
                        : NORMAL[(int) ((v ^ (crc >>> 56)) & 0xFF)] ^ (crc << 8);
    }

    /** The 32-bit data page checksum of §5.4.1. */
    public static long checksum(long seed, byte[] data, int start, int length) {
        seed = (seed + length) * 0x343FDL + 0x269EC3L;
        long sum1 = seed & 0xFFFF;
        long sum2 = (seed >>> 16) & 0xFFFF;
        int p = start;
        while (length != 0) {
            int big = Math.min(0x15B0, length);
            length -= big;
            for (int k = big >> 3; k > 0; k--) {
                for (int o : new int[] {6, 7, 4, 5, 2, 3, 0, 1}) {
                    sum1 += data[p + o] & 0xFF;
                    sum2 += sum1;
                }
                p += 8;
            }
            int rest = big & 7;
            int[] order;
            switch (rest) {
                case 1: order = new int[] {0}; break;
                case 2: order = new int[] {0, 1}; break;
                case 3: order = new int[] {0, 1, 2}; break;
                case 4: order = new int[] {2, 3, 0, 1}; break;
                case 5: order = new int[] {2, 3, 0, 1, 4}; break;
                case 6: order = new int[] {2, 3, 0, 1, 4, 5}; break;
                case 7: order = new int[] {2, 3, 0, 1, 4, 5, 6}; break;
                default: order = new int[0];
            }
            for (int o : order) {
                sum1 += data[p + o] & 0xFF;
                sum2 += sum1;
            }
            p += rest;
            sum1 %= 0xFFF1;
            sum2 %= 0xFFF1;
        }
        return (sum2 << 16) | (sum1 & 0xFFFF);
    }
}
