package io.dwg.core.io;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.Charset;
import java.util.Random;

import org.junit.jupiter.api.Test;

import io.dwg.core.version.DwgVersion;

/**
 * {@link BitWriter} against {@link BitStreamReader}: random values written and read back, and
 * random bit streams read with an {@link EncodingRecord} and written again from the values,
 * which must give the same bits.
 */
class BitWriterTest {

    private static final DwgVersion V = DwgVersion.R2000;
    private static final Charset CP = Charset.forName("windows-1252");

    /** A value of each kind, chosen by {@code kind}; written or read in the same order. */
    private interface Step {
        void write(BitWriter w, Random values);

        Object read(BitStreamReader r);
    }

    @Test
    void valuesComeBack() {
        Random random = new Random(1);
        for (int round = 0; round < 2000; round++) {
            long seed = random.nextLong();
            BitWriter w = new BitWriter(V);
            w.setTextCharset(CP);
            Object[] written = writeRandom(w, new Random(seed), 40);
            BitStreamReader r = new BitStreamReader(new ByteBufferBitInput(w.toByteArray()), V);
            r.setTextCharset(CP);
            Object[] read = readRandom(r, new Random(seed), 40);
            for (int i = 0; i < written.length; i++) {
                assertTrue(java.util.Arrays.deepEquals(new Object[] {written[i]}, new Object[] {read[i]}),
                        "round " + round + " value " + i + ": " + describe(written[i]) + " read as " + describe(read[i]));
            }
            assertEquals(w.position(), r.position(), "round " + round);
        }
    }

    /**
     * Random bytes read as a random sequence of codes, with a record; writing the values read with
     * that record gives back the bits that were read (all choices are repeated).
     */
    @Test
    void recordedChoicesGiveTheSameBits() {
        Random random = new Random(2);
        int checked = 0;
        for (int round = 0; round < 30000; round++) {
            byte[] bytes = new byte[200];
            random.nextBytes(bytes);
            long seed = random.nextLong();
            BitStreamReader r = new BitStreamReader(new ByteBufferBitInput(bytes), V);
            r.setTextCharset(CP);
            EncodingRecord record = new EncodingRecord();
            r.setRecord(record);
            Object[] values;
            try {
                values = readRandom(r, new Random(seed), 12);
            } catch (RuntimeException e) {
                continue;                       // ran out of bytes, or an unused code (BD 11)
            }
            long bits = r.position();
            if (bits > bytes.length * 8L) {
                continue;                       // read past the bytes (the input then gives zeros)
            }
            if (overflows(record)) {
                continue;                       // a modular number longer than an int holds
            }
            BitWriter w = new BitWriter(V);
            w.setTextCharset(CP);
            EncodingRecord.Replay replay = record.replay();
            w.setReplay(replay);
            writeValues(w, new Random(seed), values);
            assertTrue(replay.complete(), "round " + round + " record " + dump(record) + " kinds " + kinds(seed, 12) + " values " + java.util.Arrays.deepToString(values) + " replay stopped at " + replay.position()
                    + " (kind " + (replay.position() < record.size() ? record.kind(replay.position()) + " value " + record.value(replay.position()) : "-") + ")");
            assertEquals(bits, w.position(), "round " + round);
            byte[] out = w.toByteArray();
            for (long i = 0; i < bits; i++) {
                assertEquals(bit(bytes, i), bit(out, i), "round " + round + " bit " + i + " record " + dump(record)
                        + " kinds " + kinds(seed, 12) + " values " + java.util.Arrays.deepToString(values));
            }
            checked++;
        }
        assertTrue(checked > 3000, "only " + checked + " rounds could be checked");
    }

    @Test
    void shortestForms() {
        BitWriter w = new BitWriter(V);
        w.writeBitShort(0);           // 10
        w.writeBitShort(256);         // 11
        w.writeBitDouble(1.0);        // 01
        w.writeBitDouble(0.0);        // 10
        assertArrayEquals(new byte[] {(byte) 0b10110110}, w.toByteArray());
        w = new BitWriter(V);
        w.writeHandleReference(5, 0x1A2, 0);
        assertArrayEquals(new byte[] {0x52, 0x01, (byte) 0xA2}, w.toByteArray());
    }

    private static String dump(EncodingRecord record) {
        StringBuilder s = new StringBuilder();
        for (int i = 0; i < record.size(); i++) {
            s.append(record.kind(i)).append(':').append(record.value(i)).append(' ');
        }
        return s.toString();
    }

    private static String kinds(long seed, int n) {
        Random random = new Random(seed);
        StringBuilder s = new StringBuilder();
        for (int i = 0; i < n; i++) {
            int kind = random.nextInt(KINDS);
            randomValue(kind, random);
            s.append(kind).append(' ');
        }
        return s.toString();
    }

    private static boolean overflows(EncodingRecord record) {
        for (int i = 0; i < record.size(); i++) {
            if (record.kind(i) == EncodingRecord.MS && record.value(i) > 2
                    || record.kind(i) == EncodingRecord.MC && (record.value(i) & 0xFF) > 4
                    || record.kind(i) == EncodingRecord.H && (record.value(i) & 0xF) > 8
                    || record.kind(i) == EncodingRecord.H && (record.value(i) & 0xF) == 8
                            && ((record.value(i) >> 4) == 0xA || (record.value(i) >> 4) == 0xC)) {
                return true;
            }
        }
        return false;
    }

    private static String describe(Object o) {
        return o instanceof double[] ? java.util.Arrays.toString((double[]) o) : o + " (" + o.getClass().getSimpleName() + ")";
    }

    private static boolean bit(byte[] b, long i) {
        return ((b[(int) (i >>> 3)] >> (7 - (i & 7))) & 1) != 0;
    }

    private static final int KINDS = 14;

    private static Object[] writeRandom(BitWriter w, Random random, int n) {
        Object[] out = new Object[n];
        for (int i = 0; i < n; i++) {
            int kind = random.nextInt(KINDS);
            out[i] = randomValue(kind, random);
            write(w, kind, out[i]);
        }
        return out;
    }

    private static void writeValues(BitWriter w, Random kinds, Object[] values) {
        for (Object value : values) {
            int kind = kinds.nextInt(KINDS);
            randomValue(kind, kinds);            // keeps the random sequence as in readRandom
            write(w, kind, value);
        }
    }

    private static Object[] readRandom(BitStreamReader r, Random random, int n) {
        Object[] out = new Object[n];
        for (int i = 0; i < n; i++) {
            int kind = random.nextInt(KINDS);
            randomValue(kind, random);
            out[i] = read(r, kind);
        }
        return out;
    }

    private static Object randomValue(int kind, Random random) {
        switch (kind) {
            case 0:  return pick(random, 0, 256, random.nextInt(256), random.nextInt(65536));
            case 1:  return (int) (long) pick(random, 0L, 255L, random.nextInt() & 0xFFFFFFFFL, 256L) & 0xFFFFFFFF;
            case 2:  return pick(random, 0.0, 1.0, random.nextDouble() * 1e6 - 5e5, -0.0);
            case 3:  return random.nextInt(1 << 20);
            case 4:  return random.nextInt(1 << 26) - (1 << 25);
            case 5:  return random.nextInt() & 0x7FFFFFFF;
            case 6:  return random.nextBoolean();
            case 7:  return random.nextInt(256);
            case 8:  return random.nextLong() >>> (8 + random.nextInt(56));     // at most 7 bytes (3-bit count)
            case 9:  return pick(random, 2.5, Double.longBitsToDouble(Double.doubleToRawLongBits(2.5) ^ random.nextInt()),
                    Double.longBitsToDouble(Double.doubleToRawLongBits(2.5) ^ ((long) random.nextInt(1 << 16) << 32)), random.nextDouble());
            case 10: return pick(random, 0.0, 3.5, random.nextDouble());
            case 11: return random.nextBoolean() ? new double[] {0, 0, 1} : new double[] {random.nextDouble(), 0, 1};
            case 12: return text(random);
            default: return (long) random.nextInt(1 << 24);
        }
    }

    @SafeVarargs
    private static <T> T pick(Random random, T... options) {
        return options[random.nextInt(options.length)];
    }

    private static String text(Random random) {
        StringBuilder s = new StringBuilder();
        for (int i = random.nextInt(8); i > 0; i--) {
            s.append((char) ('a' + random.nextInt(26)));
        }
        return s.toString();
    }

    private static void write(BitWriter w, int kind, Object v) {
        switch (kind) {
            case 0:  w.writeBitShort((Integer) v); break;
            case 1:  w.writeBitLong(((Integer) v) & 0xFFFFFFFFL); break;
            case 2:  w.writeBitDouble((Double) v); break;
            case 3:  w.writeModularShort((Integer) v); break;
            case 4:  w.writeModularChar((Integer) v); break;
            case 5:  w.writeUnsignedModularChar((Integer) v); break;
            case 6:  w.writeBit((Boolean) v); break;
            case 7:  w.writeRawChar((Integer) v); break;
            case 8:  w.writeBitLongLong((Long) v); break;
            case 9:  w.writeDD((Double) v, 2.5); break;
            case 10: w.writeBitThickness((Double) v); break;
            case 11: { double[] d = (double[]) v; w.writeBitExtrusion(d[0], d[1], d[2]); break; }
            case 12: w.writeText((String) v); break;
            default: w.writeHandleReference(4, (Long) v, 0x1000); break;
        }
    }

    private static Object read(BitStreamReader r, int kind) {
        switch (kind) {
            case 0:  return r.readBitShort();
            case 1:  return r.readBitLong();
            case 2:  return r.readBitDouble();
            case 3:  return r.readModularShort();
            case 4:  return r.readModularChar();
            case 5:  return r.readUnsignedModularChar();
            case 6:  return r.getInput().readBit();
            case 7:  return r.readRawChar();
            case 8:  return r.readBitLongLong();
            case 9:  return r.readDD(2.5);
            case 10: return r.readBitThickness();
            case 11: return r.readBitExtrusion();
            case 12: return r.readText();
            default: return r.readHandleReference(0x1000);
        }
    }
}
