package io.dwg.core.io;

import java.util.Arrays;

/**
 * The choices a file made when it encoded one object, in the order they were read.
 *
 * <p>Many values of the bit stream (spec §2) can be written in more than one way: a BITSHORT 0
 * as the code 10 or as a byte 0 (§2.2), a BITDOUBLE 1.0 as the code 01 or as a raw double
 * (§2.5), a handle reference relative to the object or absolute, with as many bytes as the
 * writer chose (§2.13), a modular short with more words than needed (§2.7). The values go to
 * the model; how they were written does not, because it is not part of what the drawing says.
 * This record keeps the choices next to the model so that an object saved again in the same
 * version can be written byte for byte as it was read: {@link BitStreamReader} adds an entry
 * for each such value while it reads, {@link BitWriter} takes them back in the same order while
 * it writes.
 *
 * <p>An entry is a kind ({@code BS}, {@code BD}, ...) and a number whose meaning depends on the
 * kind (the two-bit code, the byte count, ...). {@link #VALUE} entries hold values of the file
 * that the model does not keep (see {@link BitStreamReader#keep}).
 */
public final class EncodingRecord {

    /** BITSHORT: the two-bit code. */
    public static final byte BS = 1;
    /** BITLONG: the two-bit code. */
    public static final byte BL = 2;
    /** BITDOUBLE: the two-bit code. */
    public static final byte BD = 3;
    /** BITDOUBLE WITH DEFAULT: the two-bit code. */
    public static final byte DD = 4;
    /** MODULAR SHORT: the number of words. */
    public static final byte MS = 5;
    /** MODULAR CHAR (signed or not): the number of bytes. */
    public static final byte MC = 6;
    /** Handle reference: code (high 4 bits of the low byte) and byte count (low 4 bits). */
    public static final byte H = 7;
    /** T / TU text: the two-bit code of the count shifted left by 16, the count in the low 16 bits. */
    public static final byte TEXT = 8;
    /** BITLONGLONG: the byte count. */
    public static final byte BLL = 9;
    /** Bit extrusion / bit thickness (R2000+): the flag bit, 1 when the short form was used. */
    public static final byte FLAG = 10;
    /** A value of the file the model does not hold. */
    public static final byte VALUE = 11;
    /** Text bytes that do not come back from the string through the code page: their index in {@link #bytes(int)}. */
    public static final byte TEXT_BYTES = 12;
    /** The bytes of one application's EED (spec chapter 28) as stored: their index in {@link #bytes(int)}. */
    public static final byte EED_BYTES = 13;
    /** A code of a few bits that picks one of several forms (the scale flags of INSERT and the like): the code. */
    public static final byte CHOICE = 14;

    private byte[] kinds = new byte[16];
    private long[] values = new long[16];
    private int size;
    private byte[][] bytes;
    private int byteCount;

    public void add(byte kind, long value) {
        if (size == kinds.length) {
            kinds = Arrays.copyOf(kinds, size * 2);
            values = Arrays.copyOf(values, size * 2);
        }
        kinds[size] = kind;
        values[size] = value;
        size++;
    }

    /** Adds bytes as stored, with an entry of {@code kind} ({@link #TEXT_BYTES}, {@link #EED_BYTES}). */
    public void addBytes(byte kind, byte[] data) {
        if (bytes == null) {
            bytes = new byte[2][];
        } else if (byteCount == bytes.length) {
            bytes = Arrays.copyOf(bytes, byteCount * 2);
        }
        bytes[byteCount] = data;
        add(kind, byteCount++);
    }

    public int size() {
        return size;
    }

    public byte kind(int i) {
        return kinds[i];
    }

    public long value(int i) {
        return values[i];
    }

    public byte[] bytes(int index) {
        return bytes[index];
    }

    /** Drops the spare room of the arrays, once the object has been read. */
    public void trim() {
        if (kinds.length != size) {
            kinds = Arrays.copyOf(kinds, size);
            values = Arrays.copyOf(values, size);
        }
    }

    /** Reads the entries back in order; one replay per object written. */
    public Replay replay() {
        return new Replay();
    }

    /**
     * Gives the entries back in order. When the writer asks for a kind that is not the next
     * entry, the object is no longer being written as it was read (the model changed, or the
     * writer and the reader do not visit the values in the same order): the replay stops and
     * gives nothing more, and the writer chooses the encodings itself from then on.
     */
    public final class Replay {
        private int next;
        private boolean lost;

        /** The next entry if it has this kind; otherwise -1 and the replay stops. */
        public long take(byte kind) {
            if (lost || next >= size || kinds[next] != kind) {
                lost = true;
                return -1;
            }
            return values[next++];
        }

        /** Whether the next entry has this kind, without taking it. */
        public boolean nextIs(byte kind) {
            return peekIs(0, kind);
        }

        /** Whether the entry {@code ahead} places after the next one has this kind. */
        public boolean peekIs(int ahead, byte kind) {
            return !lost && next + ahead < size && kinds[next + ahead] == kind;
        }

        /** The value of the entry {@code ahead} places after the next one (see {@link #peekIs}). */
        public long peek(int ahead) {
            return values[next + ahead];
        }

        public byte[] bytes(int index) {
            return EncodingRecord.this.bytes[index];
        }

        /** Stops the replay. */
        public void lose() {
            lost = true;
        }

        /** Whether every entry was taken, each where it was expected. */
        public boolean complete() {
            return !lost && next == size;
        }

        public boolean lost() {
            return lost;
        }

        /** Where the replay is, for messages. */
        public int position() {
            return next;
        }
    }
}
