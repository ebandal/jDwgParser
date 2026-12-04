package io.dwg.core.io;

import io.dwg.core.version.DwgVersion;

import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;

/**
 * Writes the bit codes of chapter 2 of the Open Design Specification for .dwg files: the
 * counterpart of {@link BitStreamReader}, method for method.
 *
 * <p>Bits are written most significant first within each byte; multi-byte values are
 * little-endian unless noted, as the reader expects.
 *
 * <p>Where a value can be encoded in more than one way, the writer uses the choice the file made
 * when it was read, if an {@link EncodingRecord.Replay} is set and that choice can still hold the
 * value. Otherwise it uses the shortest form, which is also what it uses for objects that were
 * not read from a file of the same version.
 */
public final class BitWriter {

    private byte[] data = new byte[256];
    private long position;                  // in bits
    private final DwgVersion version;
    private Charset textCharset = StandardCharsets.US_ASCII;
    private EncodingRecord.Replay replay;

    public BitWriter(DwgVersion version) {
        this.version = version;
    }

    public DwgVersion version() {
        return version;
    }

    /** Character set for T strings (R2004 and earlier), the drawing's code page. */
    public void setTextCharset(Charset textCharset) {
        if (textCharset != null) {
            this.textCharset = textCharset;
        }
    }

    /** The choices to repeat (null: choose the shortest forms). */
    private java.util.function.LongPredicate absent;
    private final java.util.List<Long> nulled = new java.util.ArrayList<>();

    /**
     * Handles of objects that are not written: a reference to one is written as null and noted
     * ({@link #nulledReferences}).
     */
    public void setAbsent(java.util.function.LongPredicate absent) { this.absent = absent; }

    /** The handles of the references written as null because their object is not written. */
    public java.util.List<Long> nulledReferences() { return nulled; }

    private java.util.function.Consumer<String> loss;

    /** Where to report a value the version written cannot hold (one call per value); none by default. */
    public void setLoss(java.util.function.Consumer<String> loss) { this.loss = loss; }

    /** Reports a value the version written cannot hold. */
    public void lost(String what) {
        if (loss != null) {
            loss.accept(what);
        }
    }

    public void setReplay(EncodingRecord.Replay replay) {
        this.replay = replay;
    }

    public EncodingRecord.Replay replay() {
        return replay;
    }

    /** The recorded choice of this kind, or -1 when there is none (or the replay is lost). */
    private long recorded(byte kind) {
        return replay == null ? -1 : replay.take(kind);
    }

    /** Gives up the replay: the recorded choice no longer fits the value. */
    private void lose() {
        if (replay != null) {
            replay.lose();
        }
    }

    public long position() {
        return position;
    }

    /** The bytes written; the last byte is padded with zero bits. */
    public byte[] toByteArray() {
        return Arrays.copyOf(data, (int) ((position + 7) >>> 3));
    }

    // ---------------------------------------------------------------------------------------
    // bits and raw values
    // ---------------------------------------------------------------------------------------

    private void ensure(long bits) {
        long bytes = (position + bits + 7) >>> 3;
        if (bytes > data.length) {
            data = Arrays.copyOf(data, (int) Math.max(bytes, data.length * 2L));
        }
    }

    public void writeBit(boolean bit) {
        ensure(1);
        int index = (int) (position >>> 3);
        int shift = 7 - (int) (position & 7);
        if (bit) {
            data[index] |= (byte) (1 << shift);
        } else {
            data[index] &= (byte) ~(1 << shift);
        }
        position++;
    }

    /** The low {@code n} bits of {@code value}, most significant first (n ≤ 32). */
    public void writeBits(int value, int n) {
        for (int i = n - 1; i >= 0; i--) {
            writeBit(((value >>> i) & 1) != 0);
        }
    }

    private void writeByte(int value) {
        if ((position & 7) == 0) {
            ensure(8);
            data[(int) (position >>> 3)] = (byte) value;
            position += 8;
        } else {
            writeBits(value & 0xFF, 8);
        }
    }

    private void littleEndian(long value, int count) {
        for (int i = 0; i < count; i++) {
            writeByte((int) (value >>> (8 * i)));
        }
    }

    private void bigEndian(long value, int count) {
        for (int i = count - 1; i >= 0; i--) {
            writeByte((int) (value >>> (8 * i)));
        }
    }

    /** Copies raw bytes at the current bit position. */
    public void writeBytes(byte[] bytes) {
        writeBytes(bytes, 0, bytes.length);
    }

    public void writeBytes(byte[] bytes, int offset, int length) {
        for (int i = offset; i < offset + length; i++) {
            writeByte(bytes[i]);
        }
    }

    /** RC (§2): one byte. */
    public void writeRawChar(int value) {
        writeByte(value);
    }

    /** RS (§2): a short, least significant byte first. */
    public void writeRawShort(int value) {
        littleEndian(value, 2);
    }

    /** RL (§2): a long, least significant byte first. */
    public void writeRawLong(long value) {
        littleEndian(value, 4);
    }

    /** Overwrites the RL at {@code bitPosition} (a size known only after what follows it). */
    public void patchRawLong(long bitPosition, long value) {
        long end = position;
        position = bitPosition;
        writeRawLong(value);
        position = end;
    }

    /** RD: an IEEE 754 double, 8 bytes. */
    public void writeRawDouble(double value) {
        littleEndian(Double.doubleToRawLongBits(value), 8);
    }

    /** A raw short stored most significant byte first, as in the object map (§23). */
    public void writeBigEndianShort(int value) {
        bigEndian(value, 2);
    }

    // ---------------------------------------------------------------------------------------
    // integers
    // ---------------------------------------------------------------------------------------

    /**
     * BOT, the object type of R2010+ (§2.12): 00 a byte, 01 a byte + 0x1F0, 10 a raw short.
     * The shortest form (not yet checked against a file for other forms).
     */
    public void writeBOT(int type) {
        if (type < 0x100) {
            writeBits(0, 2);
            writeByte(type);
        } else if (type >= 0x1F0 && type < 0x2F0) {
            writeBits(1, 2);
            writeByte(type - 0x1F0);
        } else {
            writeBits(2, 2);
            littleEndian(type, 2);
        }
    }

    /** BITSHORT (§2.2): 00 a short follows, 01 an unsigned byte follows, 10 is 0, 11 is 256. */
    public void writeBitShort(int value) {
        int v = value & 0xFFFF;
        int code = (int) recorded(EncodingRecord.BS);
        if (code < 0 || !(code == 0 || code == 1 && v <= 0xFF || code == 2 && v == 0 || code == 3 && v == 256)) {
            if (code >= 0) {
                lose();
            }
            code = v == 0 ? 2 : v == 256 ? 3 : v <= 0xFF ? 1 : 0;
        }
        writeBits(code, 2);
        if (code == 0) {
            littleEndian(v, 2);
        } else if (code == 1) {
            writeByte(v);
        }
    }

    /** BITLONG (§2.3): 00 a long follows, 01 an unsigned byte follows, 10 is 0. */
    public void writeBitLong(long value) {
        long v = value & 0xFFFFFFFFL;
        int code = (int) recorded(EncodingRecord.BL);
        if (code < 0 || !(code == 0 || code == 1 && v <= 0xFF || code == 2 && v == 0 || code == 3 && v == 256)) {
            if (code >= 0) {
                lose();
            }
            code = v == 0 ? 2 : v <= 0xFF ? 1 : 0;
        }
        writeBits(code, 2);
        if (code == 0) {
            littleEndian(v, 4);
        } else if (code == 1) {
            writeByte((int) v);
        }
    }

    /** BITLONGLONG (§2.4): a 3-bit byte count (see {@link BitStreamReader#readBitLongLong}), then the bytes. */
    public void writeBitLongLong(long value) {
        int needed = 0;
        while (needed < 8 && (value >>> (8 * needed)) != 0) {
            needed++;
        }
        if (needed > 7) {
            throw new IllegalArgumentException("a BITLONGLONG holds at most 7 bytes: " + Long.toHexString(value));
        }
        int count = (int) recorded(EncodingRecord.BLL);
        if (count < needed || count > 7) {
            if (count >= 0) {
                lose();
            }
            count = needed;
        }
        writeBits(count, 3);
        littleEndian(value, count);
    }

    /** Modular char (§2.6) with the sign flag in the last byte. */
    public void writeModularChar(int value) {
        long magnitude = Math.abs((long) value);
        int needed = 1;
        while (magnitude >= (1L << (7 * (needed - 1) + 6))) {
            needed++;
        }
        long recorded = recorded(EncodingRecord.MC);
        int count = recorded < 0 ? -1 : (int) recorded & 0xFF;
        boolean negativeZero = recorded >= 0 && (recorded & 0x100) != 0 && value == 0;
        if (count < needed || count > 5) {
            if (count >= 0) {
                lose();
            }
            count = needed;
        }
        for (int i = 0; i < count - 1; i++) {
            writeByte((int) (0x80 | ((magnitude >>> (7 * i)) & 0x7F)));
        }
        int last = (int) ((magnitude >>> (7 * (count - 1))) & 0x3F);
        writeByte(value < 0 || negativeZero ? last | 0x40 : last);
    }

    /** Modular char without the sign flag (§2.6, last paragraph). */
    public void writeUnsignedModularChar(long value) {
        int needed = 1;
        while (needed < 10 && (value >>> (7 * needed)) != 0) {
            needed++;
        }
        int count = (int) recorded(EncodingRecord.MC);
        if (count < needed || count > 10) {
            if (count >= 0) {
                lose();
            }
            count = needed;
        }
        for (int i = 0; i < count; i++) {
            int b = (int) ((value >>> (7 * i)) & 0x7F);
            writeByte(i < count - 1 ? b | 0x80 : b);
        }
    }

    /** Modular short (§2.7): shorts of 15 value bits, the high bit set while another follows. */
    public void writeModularShort(int value) {
        writeModularShort(value, (int) recorded(EncodingRecord.MS));
    }

    /** {@link #writeModularShort(int)} with {@code words} shorts if they hold the value (-1: the fewest). */
    public void writeModularShort(int value, int words) {
        long v = value & 0xFFFFFFFFL;
        int needed = 1;
        while ((v >>> (15 * needed)) != 0) {
            needed++;
        }
        int count = words;
        if (count < needed || count > 4) {
            if (count >= 0) {
                lose();
            }
            count = needed;
        }
        for (int i = 0; i < count; i++) {
            int word = (int) ((v >>> (15 * i)) & 0x7FFF);
            littleEndian(i < count - 1 ? word | 0x8000 : word, 2);
        }
    }

    // ---------------------------------------------------------------------------------------
    // doubles
    // ---------------------------------------------------------------------------------------

    private static final long ONE = Double.doubleToRawLongBits(1.0);
    private static final long ZERO = Double.doubleToRawLongBits(0.0);

    /** BITDOUBLE (§2.5): 00 a raw double follows, 01 is 1.0, 10 is 0.0. */
    public void writeBitDouble(double value) {
        long bits = Double.doubleToRawLongBits(value);
        int code = (int) recorded(EncodingRecord.BD);
        if (code < 0 || !(code == 0 || code == 1 && bits == ONE || code == 2 && bits == ZERO)) {
            if (code >= 0) {
                lose();
            }
            code = bits == ONE ? 1 : bits == ZERO ? 2 : 0;
        }
        writeBits(code, 2);
        if (code == 0) {
            littleEndian(bits, 8);
        }
    }

    public void write2BitDouble(double x, double y) {
        writeBitDouble(x);
        writeBitDouble(y);
    }

    public void write3BitDouble(double x, double y, double z) {
        writeBitDouble(x);
        writeBitDouble(y);
        writeBitDouble(z);
    }

    public void write3BitDouble(io.dwg.core.type.Point3D p) {
        write3BitDouble(p.x(), p.y(), p.z());
    }

    public void writeBitExtrusion(double[] v) {
        writeBitExtrusion(v[0], v[1], v[2]);
    }

    public void write2RawDouble(double x, double y) {
        writeRawDouble(x);
        writeRawDouble(y);
    }

    public void write3RawDouble(double x, double y, double z) {
        writeRawDouble(x);
        writeRawDouble(y);
        writeRawDouble(z);
    }

    /**
     * BitDouble With Default, DD (§2.9): 00 the default; 01 four bytes replace bytes 0–3;
     * 10 six bytes, the first two replace bytes 4–5 and the last four bytes 0–3; 11 a raw double.
     */
    public void writeDD(double value, double defaultValue) {
        long bits = Double.doubleToRawLongBits(value);
        long def = Double.doubleToRawLongBits(defaultValue);
        int code = (int) recorded(EncodingRecord.DD);
        if (code < 0 || !fitsDD(code, bits, def)) {
            if (code >= 0) {
                lose();
            }
            code = 0;
            while (!fitsDD(code, bits, def)) {
                code++;
            }
        }
        writeBits(code, 2);
        if (code == 1) {
            littleEndian(bits, 4);
        } else if (code == 2) {
            littleEndian(bits >>> 32, 2);
            littleEndian(bits, 4);
        } else if (code == 3) {
            littleEndian(bits, 8);
        }
    }

    private static boolean fitsDD(int code, long bits, long def) {
        switch (code) {
            case 0:  return bits == def;
            case 1:  return (bits & 0xFFFFFFFF00000000L) == (def & 0xFFFFFFFF00000000L);
            case 2:  return (bits & 0xFFFF000000000000L) == (def & 0xFFFF000000000000L);
            default: return true;
        }
    }

    /**
     * Bit Extrusion (§2.8): R13–R14 a 3BD; R2000+ one bit, set for (0, 0, 1), otherwise a 3BD
     * follows.
     */
    public void writeBitExtrusion(double x, double y, double z) {
        if (version.from(DwgVersion.R2000)) {
            boolean unit = Double.doubleToRawLongBits(x) == ZERO && Double.doubleToRawLongBits(y) == ZERO
                    && Double.doubleToRawLongBits(z) == ONE;
            boolean flag = flag(unit);
            writeBit(flag);
            if (flag) {
                return;
            }
        }
        write3BitDouble(x, y, z);
    }

    /** BitThickness (§2.10): R13–R14 a BD; R2000+ one bit, set for 0.0, otherwise a BD follows. */
    public void writeBitThickness(double value) {
        if (version.from(DwgVersion.R2000)) {
            boolean flag = flag(Double.doubleToRawLongBits(value) == ZERO);
            writeBit(flag);
            if (flag) {
                return;
            }
        }
        writeBitDouble(value);
    }

    /**
     * Counterpart of {@link BitStreamReader#readShortFormFlag}: writes and returns the flag, the
     * recorded one if the value allows it, else set whenever {@code shortFormPossible}.
     */
    public boolean writeShortFormFlag(boolean shortFormPossible) {
        boolean flag = flag(shortFormPossible);
        writeBit(flag);
        return flag;
    }

    /**
     * Counterpart of {@link BitStreamReader#readChoice}: writes and returns the recorded code if
     * {@code fits} accepts it, else the first code of {@code preferred} that it accepts.
     */
    public int writeChoice(int n, java.util.function.IntPredicate fits, int... preferred) {
        int code = (int) recorded(EncodingRecord.CHOICE);
        if (code < 0 || !fits.test(code)) {
            if (code >= 0) {
                lose();
            }
            code = -1;
            for (int p : preferred) {
                if (fits.test(p)) {
                    code = p;
                    break;
                }
            }
            if (code < 0) {
                throw new IllegalArgumentException("no code fits");
            }
        }
        writeBits(code, n);
        return code;
    }

    /** The short-form flag: the recorded one if it can hold the value, else the short form when it can. */
    private boolean flag(boolean shortFormPossible) {
        long recorded = recorded(EncodingRecord.FLAG);
        if (recorded == 1 && !shortFormPossible) {
            lose();
            return false;
        }
        return recorded >= 0 ? recorded == 1 : shortFormPossible;
    }

    // ---------------------------------------------------------------------------------------
    // colors and handles
    // ---------------------------------------------------------------------------------------

    /** CmColor (§2.11), R15 and earlier: a BS color index. */
    public void writeCmColor(int index) {
        writeBitShort(index);
    }

    /**
     * A handle reference (§2.13): code in the high 4 bits of a byte, the byte count in the low 4,
     * then the bytes, most significant first.
     *
     * <p>Without a recorded form the reference is written with {@code code} and the fewest bytes.
     * Codes 2–5 tell the kind of reference (soft/hard owner/pointer); the relative codes 6, 8,
     * 0xA and 0xC tell the handle from {@code containingHandle}.
     *
     * @param code the code to use when nothing is recorded (0 for a plain handle)
     */
    public void writeHandleReference(int code, long handle, long containingHandle) {
        if (handle != 0 && absent != null && absent.test(handle)) {
            nulled.add(handle);             // a reference to an object that is not written: null
            handle = 0;
        }
        long recorded = recorded(EncodingRecord.H);
        if (recorded >= 0) {
            int c = (int) (recorded >>> 4) & 0xF;
            int length = (int) recorded & 0xF;
            long value = handleValue(c, handle, containingHandle);
            if ((c == 0x6 || c == 0x8) && length > 0 && expresses(c, handle, containingHandle)) {
                value = kept(0);                // the unused bytes, as they were
            }
            if (expresses(c, handle, containingHandle) && length <= 8 && (length == 8 || (value >>> (8 * length)) == 0)) {
                writeBits(c, 4);
                writeBits(length, 4);
                bigEndian(value, length);
                return;
            }
            lose();
        }
        int length = 0;
        while (length < 8 && (handle >>> (8 * length)) != 0) {
            length++;
        }
        writeBits(code, 4);
        writeBits(length, 4);
        bigEndian(handle, length);
    }

    /**
     * The owner of an object (a soft pointer, §2.13) of {@code containing}. With a record as it
     * was; without one, as the AutoCAD files of the samples have it (not a rule known from the
     * specification; the samples settled it: every owner of the non-entity objects of the R2004 to
     * R2013 samples, 17,237): code 8 when the owner is the handle before, 6 when it is the handle
     * after, 0xC (an offset below) or 0xA (an offset above) when the offset is smaller than the
     * owner's handle, code 4 (the handle itself) otherwise; always code 4 when
     * {@link #setAbsoluteOwners} says so.
     */
    public void writeOwnerReference(long handle, long containing) {
        if (replay != null && replay.nextIs(EncodingRecord.H) || absoluteOwners) {
            writeHandleReference(4, handle, containing);
            return;
        }
        if (handle != 0 && absent != null && absent.test(handle)) {
            nulled.add(handle);
            handle = 0;
        }
        if (handle != 0 && handle == containing - 1) {
            writeBits(0x8, 4);
            writeBits(0, 4);
            return;
        }
        if (handle != 0 && handle == containing + 1) {
            writeBits(0x6, 4);
            writeBits(0, 4);
            return;
        }
        int absolute = byteCount(handle);
        long distance = handle < containing ? containing - handle : handle - containing;
        if (handle != 0 && distance < handle) {
            int offset = byteCount(distance);
            writeBits(handle < containing ? 0xC : 0xA, 4);
            writeBits(offset, 4);
            bigEndian(distance, offset);
            return;
        }
        writeBits(4, 4);
        writeBits(absolute, 4);
        bigEndian(handle, absolute);
    }

    private boolean absoluteOwners;

    private boolean referencedNotHeld;

    /**
     * Whether the objects come from a file that does not hold the 64-flag of table records
     * (R2007+): it is then written set, as every table record of the R13-R2004 samples has it.
     */
    public void setReferencedNotHeld(boolean notHeld) { this.referencedNotHeld = notHeld; }

    public boolean referencedNotHeld() { return referencedNotHeld; }

    /** Owners as their handles (code 4) without a record: the R2018 files of maintenance version 4 have all so. */
    public void setAbsoluteOwners(boolean absolute) { this.absoluteOwners = absolute; }

    private static int byteCount(long v) {
        int n = 0;
        while (n < 8 && (v >>> (8 * n)) != 0) {
            n++;
        }
        return n;
    }

    /** Whether code {@code c} can express {@code handle} from {@code containing}. */
    private static boolean expresses(int c, long handle, long containing) {
        switch (c) {
            case 0x6: return handle == containing + 1;
            case 0x8: return handle == containing - 1;
            case 0xA: return handle >= containing;
            case 0xC: return handle <= containing;
            default:  return true;
        }
    }

    /** The number stored for {@code handle} with code {@code c} (see {@link #expresses}). */
    private static long handleValue(int c, long handle, long containing) {
        switch (c) {
            case 0x6:
            case 0x8: return 0;
            case 0xA: return handle - containing;
            case 0xC: return containing - handle;
            default:  return handle;
        }
    }

    /**
     * A handle reference the model does not hold, read with {@code keep(readHandleReference(...))}:
     * the recorded handle in its recorded form; {@code otherwise} with {@code code} when nothing
     * was recorded.
     */
    public void writeKeptHandleReference(int code, long otherwise, long containingHandle) {
        long handle = otherwise;
        if (replay != null && replay.nextIs(EncodingRecord.H)) {
            long form = replay.peek(0);
            int c = (int) (form >>> 4) & 0xF;
            int ahead = (c == 0x6 || c == 0x8) && (form & 0xF) > 0 ? 2 : 1;
            if (replay.peekIs(ahead, EncodingRecord.VALUE)) {
                handle = replay.peek(ahead);
            }
        }
        writeHandleReference(code, handle, containingHandle);
        kept(handle);
    }

    /**
     * The kept value {@code ahead} entries on, without taking it: for a value read with
     * {@code keep(readBitShort())} and the like, where the record holds the encoding of the value
     * first and the value after it. Take it with {@link #kept} once the value is written.
     */
    public long peekKept(int ahead, long otherwise) {
        return replay != null && replay.peekIs(ahead, EncodingRecord.VALUE) ? replay.peek(ahead) : otherwise;
    }

    /** A BITSHORT read with {@code keep(readBitShort())}: the kept value, or {@code otherwise}. */
    public void writeKeptBitShort(int otherwise) {
        int value = (int) peekKept(1, otherwise);
        writeBitShort(value);
        kept(value);
    }

    /**
     * A value the model does not hold, noted by {@link BitStreamReader#keep} when the object was
     * read; {@code otherwise} when nothing was noted.
     */
    public long kept(long otherwise) {
        if (replay != null && replay.nextIs(EncodingRecord.VALUE)) {
            return replay.take(EncodingRecord.VALUE);      // any value, -1 included
        }
        lose();                                            // the record no longer lines up
        return otherwise;
    }

    // ---------------------------------------------------------------------------------------
    // text
    // ---------------------------------------------------------------------------------------

    /** T: a BS byte count, then the bytes in the drawing's code page. */
    public void writeText(String text) {
        byte[] bytes = text.getBytes(textCharset);
        long recorded = recorded(EncodingRecord.TEXT);
        if (replay != null && !replay.lost() && replay.nextIs(EncodingRecord.TEXT_BYTES)) {
            byte[] stored = replay.bytes((int) replay.take(EncodingRecord.TEXT_BYTES));
            if (new String(stored, textCharset).equals(text)) {
                bytes = stored;
            }
        }
        if (recorded < 0 && bytes.length > 0) {
            // without a record a text ends with a NUL that its count includes, as AutoCAD writes
            // them (R14-R2004 samples written again without their record: 7,728 of 11,116
            // objects the same bytes with it, 4,097 without; the specification does not say)
            recorded = shortest(bytes.length + 1);
        }
        writeCounted(recorded, bytes.length, 1);
        writeBytes(bytes);
        padText(recorded, bytes.length, 1);
    }

    /** A BS count with the code of its shortest form, as a recorded count is kept. */
    private static long shortest(int count) {
        int code = count == 0 ? 2 : count == 256 ? 3 : count <= 0xFF ? 1 : 0;
        return (long) code << 16 | count;
    }


    /** TU: a BS character count, then UTF-16LE characters. */
    public void writeUnicodeText(String text) {
        long recorded = recorded(EncodingRecord.TEXT);
        writeCounted(recorded, text.length(), 2);
        for (int i = 0; i < text.length(); i++) {
            littleEndian(text.charAt(i), 2);
        }
        padText(recorded, text.length(), 2);
    }

    /**
     * TV: T up to R2004, TU from R2007; into the string stream once {@link #startStringStream}
     * was called (R2007+ objects, §20.1).
     */
    public void writeVariableText(String text) {
        if (strings != null) {
            strings.writeUnicodeText(text);
        } else if (version.usesUnicode()) {
            writeUnicodeText(text);
        } else {
            writeText(text);
        }
    }

    private BitWriter strings;

    /**
     * From now on the TV texts go into a string stream of their own (R2007+ objects, §20.1),
     * written with the same record, in the order they come.
     */
    public void startStringStream() {
        strings = new BitWriter(version);
        strings.textCharset = textCharset;
        strings.replay = replay;
    }

    /** The string stream started by {@link #startStringStream}, or null. */
    public BitWriter stringStream() { return strings; }

    /** Ends the string stream: later texts are written here again. */
    public void endStringStream() { strings = null; }

    /**
     * Ends the string stream and writes it here, as R2007+ objects and header variables end their
     * data (§20.1): the strings, their size in bits (RS; from 0x8000 bits two RS, the high part
     * first and the low part with 0x8000 set), and the bit telling there are strings; a 0 bit
     * only when there are none.
     */
    public void endStringStreamInData() {
        BitWriter s = strings;
        strings = null;
        long bits = s.position();
        if (bits == 0) {
            writeBit(false);
            return;
        }
        writeBitsOf(s, bits);
        if (bits >= 0x8000) {
            writeRawShort((int) (bits >>> 15));
            writeRawShort((int) (bits & 0x7FFF) | 0x8000);
        } else {
            writeRawShort((int) bits);
        }
        writeBit(true);
    }

    /** Copies the first {@code bits} bits of {@code other} here. */
    public void writeBitsOf(BitWriter other, long bits) {
        byte[] b = other.data;
        for (long at = 0; at < bits; at++) {
            writeBit(((b[(int) (at >>> 3)] >>> (7 - (at & 7))) & 1) != 0);
        }
    }

    /** The BS count of a text: the recorded count (the text then padded with NULs) if it is not shorter. */
    private void writeCounted(long recorded, int length, int unit) {
        int count = length;
        int code;
        if (recorded >= 0 && (recorded & 0xFFFF) >= length) {
            count = (int) (recorded & 0xFFFF);
            code = (int) (recorded >>> 16) & 3;
            if (!(code == 0 || code == 1 && count <= 0xFF || code == 2 && count == 0 || code == 3 && count == 256)) {
                code = -1;
            }
        } else {
            if (recorded >= 0) {
                lose();
            }
            code = -1;
        }
        if (code < 0) {
            code = count == 0 ? 2 : count == 256 ? 3 : count <= 0xFF ? 1 : 0;
        }
        writeBits(code, 2);
        if (code == 0) {
            littleEndian(count, 2);
        } else if (code == 1) {
            writeByte(count);
        }
    }

    private void padText(long recorded, int length, int unit) {
        if (recorded >= 0 && (recorded & 0xFFFF) > length) {
            for (long i = (recorded & 0xFFFF) - length; i > 0; i--) {
                littleEndian(0, unit);
            }
        }
    }
}
