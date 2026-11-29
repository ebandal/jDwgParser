package io.dwg.core.util;

/**
 * The CRC random encoding of R2007 files, written from the Open Design Specification for .dwg
 * files, section 5.11: a table of 0x270 values made from a 64-bit seed, a padding table of the
 * first 0x80 of them, and an index that runs through the table as values are taken. Encoding
 * spreads 10 bits of a value over 64 random bits; decoding takes them out again.
 */
public final class R2007Random {

    private static final int SIZE = 0x270;

    private final int[] table = new int[SIZE];
    private final int[] padding = new int[0x80];
    private int index;

    public R2007Random(long seed) {
        table[0] = (int) seed * 0x343FD + 0x269EC3;
        table[1] = (int) (seed >>> 32) * 0x343FD + 0x269EC3;
        int value = table[1];
        for (int i = 2; i < SIZE; i++) {
            value = ((value >>> 30) ^ value) * 0x6C078965 + i;
            table[i] = value;
        }
        for (int i = 0; i < 0x80; i++) {
            if (index >= SIZE) {
                index = 0;
            }
            padding[i] = table[index];
            index++;
        }
    }

    /** The padding table as bytes, little endian (§5.11: 0x80 values). */
    public byte[] padding() {
        byte[] out = new byte[0x200];
        for (int i = 0; i < 0x80; i++) {
            for (int b = 0; b < 4; b++) {
                out[4 * i + b] = (byte) (padding[i] >>> (8 * b));
            }
        }
        return out;
    }

    /** GetNextUInt64 of §5.11: the index moves on by 2 and the two values there are taken. */
    public long next() {
        index += 2;
        if (index >= SIZE) {
            index = 0;
        }
        long low = table[index] & 0xFFFFFFFFL;
        long high = table[index + 1] & 0xFFFFFFFFL;
        return low | high << 32;
    }

    /** Encode of §5.11: the 10 low bits of {@code value} spread over a random 64-bit value. */
    public long encode(int value) {
        long random = next();
        long lo = random & 0x0DF7DF7DFL;
        long hi = (random >>> 32) & 0x0F7DF7DF7L;
        if ((value & 0x200) != 0) lo |= 0x20;
        if ((value & 0x100) != 0) lo |= 0x800;
        if ((value & 0x80) != 0) lo |= 0x20000;
        if ((value & 0x40) != 0) lo |= 0x800000;
        if ((value & 0x20) != 0) lo |= 0x20000000;
        if ((value & 0x10) != 0) hi |= 0x08;
        if ((value & 0x8) != 0) hi |= 0x200;
        if ((value & 0x4) != 0) hi |= 0x8000;
        if ((value & 0x2) != 0) hi |= 0x200000;
        if ((value & 0x1) != 0) hi |= 0x8000000;
        return (lo & 0xFFFFFFFFL) | hi << 32;
    }

    /** Decode of §5.11. */
    public static int decode(long value) {
        int result = 0;
        long hi = value >>> 32;
        long lo = value & 0xFFFFFFFFL;
        if ((hi & 0x8000000) != 0) result |= 0x01;
        if ((hi & 0x200000) != 0) result |= 0x02;
        if ((hi & 0x8000) != 0) result |= 0x04;
        if ((hi & 0x200) != 0) result |= 0x08;
        if ((hi & 0x8) != 0) result |= 0x10;
        if ((lo & 0x20000000) != 0) result |= 0x20;
        if ((lo & 0x800000) != 0) result |= 0x40;
        if ((lo & 0x20000) != 0) result |= 0x80;
        if ((lo & 0x800) != 0) result |= 0x100;
        if ((lo & 0x20) != 0) result |= 0x200;
        return result;
    }
}
