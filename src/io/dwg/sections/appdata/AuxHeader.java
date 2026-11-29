package io.dwg.sections.appdata;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * The auxiliary file header (spec §27) of R2000 files: 123 bytes of raw values.
 *
 * <p>Found on the 34 R2000 samples where the spec's list differs: the two RLs before TDCREATE
 * (listed for R2018+) are there, and the header ends after the four RLs that follow the second
 * number of saves (the three RS of the list are not there). TDCREATE, TDUPDATE and HANDSEED are
 * those of the header variables in all 34 files. VERSION and MAINTENANCE are those of the file
 * header (0x11, 0x12) in 33 (PolyLine2D.dwg: 23/6 against 31/8), so they are kept as read.
 * SAVES_AGAIN equals SAVES in 32 (14 against 15, 0 against 3 in the others): its difference to
 * SAVES is kept. The other fields are kept as read; their meaning is the spec's guess or unknown
 * (MAGIC is FF 77 01 in 24 files, FF 88 01 in 8 and 00 77 01 in 2).
 *
 * <p>{@link #write} fills the fields that come from the drawing and writes the others as read
 * (or, for a header not read from a file, as the spec lists them, with the versions given).
 */
public final class AuxHeader {

    /** Name and size in bytes of each field, in order. */
    private static final Object[][] FIELDS = {
        {"MAGIC", 3}, {"VERSION", 2}, {"MAINTENANCE", 2}, {"SAVES", 4}, {"MINUS_ONE", 4},
        {"SAVES_PART1", 2}, {"SAVES_PART2", 2}, {"ZERO_1", 4}, {"VERSION_2", 2}, {"MAINTENANCE_2", 2},
        {"VERSION_3", 2}, {"MAINTENANCE_3", 2}, {"RS_1", 2}, {"RS_2", 2}, {"RS_3", 2}, {"RS_4", 2},
        {"RS_5", 2}, {"RS_6", 2}, {"ZERO_2", 4}, {"ZERO_3", 4}, {"ZERO_4", 4}, {"RL_1", 4}, {"RL_2", 4},
        {"TDCREATE_DAY", 4}, {"TDCREATE_MS", 4}, {"TDUPDATE_DAY", 4}, {"TDUPDATE_MS", 4},
        {"HANDSEED", 4}, {"PLOT_STAMP", 4}, {"ZERO_5", 2}, {"SAVES_DIFFERENCE", 2}, {"ZERO_6", 4},
        {"ZERO_7", 4}, {"ZERO_8", 4}, {"SAVES_AGAIN", 4}, {"ZERO_9", 4}, {"ZERO_10", 4}, {"ZERO_11", 4},
        {"ZERO_12", 4},
    };
    public static final int SIZE = 123;

    private final Map<String, Long> values = new LinkedHashMap<>();
    /** R2018+: the three RS after the fields (§8: zero in all 19 R2018 samples), as read. */
    private byte[] tail = new byte[0];
    /** Whether the versions are to be written as given (a header not read from a file). */
    private boolean standard;

    private AuxHeader() {
    }

    /** A header with the values the spec lists (for a drawing not read from an R2000 file). */
    public static AuxHeader standard() {
        AuxHeader a = new AuxHeader();
        a.standard = true;
        for (Object[] f : FIELDS) {
            a.values.put((String) f[0], 0L);
        }
        a.values.put("MAGIC", 0x0177FFL);          // FF 77 01
        a.values.put("MINUS_ONE", 0xFFFFFFFFL);
        a.values.put("RS_1", 0x0005L);
        a.values.put("RS_2", 0x0893L);
        a.values.put("RS_3", 0x0005L);
        a.values.put("RS_4", 0x0893L);
        a.values.put("RS_6", 0x0001L);
        return a;
    }

    /** Reads the 123 bytes (R2018+: 129, three RS more); null when they are not of that size. */
    public static AuxHeader read(byte[] b) {
        if (b == null || (b.length != SIZE && b.length != SIZE + 6)) {
            return null;
        }
        AuxHeader a = new AuxHeader();
        a.tail = java.util.Arrays.copyOfRange(b, SIZE, b.length);
        int at = 0;
        for (Object[] f : FIELDS) {
            int size = (Integer) f[1];
            long v = 0;
            for (int i = size - 1; i >= 0; i--) {
                v = v << 8 | (b[at + i] & 0xFF);
            }
            a.values.put((String) f[0], v);
            at += size;
        }
        return a;
    }

    public long get(String name) { return values.get(name); }

    /**
     * The 123 bytes, with the fields that come from the drawing: the number of saves (SAVES_AGAIN
     * keeps its difference to it: not yet checked against a file that was saved again), TDCREATE,
     * TDUPDATE and HANDSEED (−1 when it does not fit); for a standard header also the versions
     * of the file header.
     */
    public byte[] write(int version, int maintenance, long saves, int createDay, int createMs,
                        int updateDay, int updateMs, long handseed) {
        Map<String, Long> v = new LinkedHashMap<>(values);
        if (standard) {
            v.put("VERSION", (long) version);
            v.put("MAINTENANCE", (long) maintenance);
            v.put("VERSION_2", (long) version);
            v.put("MAINTENANCE_2", (long) maintenance);
            v.put("VERSION_3", (long) version);
            v.put("MAINTENANCE_3", (long) maintenance);
        }
        long again = values.get("SAVES_AGAIN") - values.get("SAVES") + saves;
        v.put("SAVES", saves);
        v.put("SAVES_AGAIN", again & 0xFFFFFFFFL);
        v.put("TDCREATE_DAY", (long) createDay);
        v.put("TDCREATE_MS", (long) createMs);
        v.put("TDUPDATE_DAY", (long) updateDay);
        v.put("TDUPDATE_MS", (long) updateMs);
        v.put("HANDSEED", handseed >= 0 && handseed < 0x7FFFFFFFL ? handseed : 0xFFFFFFFFL);
        byte[] out = new byte[SIZE + tail.length];
        System.arraycopy(tail, 0, out, SIZE, tail.length);
        ByteBuffer bb = ByteBuffer.wrap(out).order(ByteOrder.LITTLE_ENDIAN);
        int at = 0;
        for (Object[] f : FIELDS) {
            int size = (Integer) f[1];
            long x = v.get((String) f[0]);
            for (int i = 0; i < size; i++) {
                bb.put(at + i, (byte) (x >>> (8 * i)));
            }
            at += size;
        }
        return out;
    }
}
