package io.dwg.format.r2000;

/** Byte-level helpers for the object data of R13–R2000 files. */
public final class R2000Objects {

    private R2000Objects() {
    }

    /**
     * The [start, end) of the object at {@code start}: its MS size (§2.7), that many bytes, and
     * the CRC. Null when it does not fit in the file.
     */
    public static long[] extent(byte[] file, long start) {
        return extent(file, start, false);
    }

    /**
     * As {@link #extent(byte[], long)}; with {@code handleSize} (R2010+) the MC size of the handle
     * stream follows the MS size (§20.1) and is not counted in it.
     */
    public static long[] extent(byte[] file, long start, boolean handleSize) {
        int pos = (int) start;
        long size = 0;
        int shift = 0;
        int word;
        do {
            if (pos + 2 > file.length || shift > 60) {
                return null;
            }
            word = (file[pos] & 0xFF) | (file[pos + 1] & 0xFF) << 8;
            pos += 2;
            size |= (long) (word & 0x7FFF) << shift;
            shift += 15;
        } while ((word & 0x8000) != 0);
        if (handleSize) {
            int n = 0;
            while (pos < file.length && (file[pos++] & 0x80) != 0) {
                if (++n > 9) {
                    return null;
                }
            }
        }
        long end = pos + size + 2;
        return end <= file.length ? new long[] {start, end} : null;
    }

    /** The first position of {@code what} in {@code file} from {@code from}, or -1. */
    public static long find(byte[] file, byte[] what, long from) {
        outer:
        for (int i = (int) Math.max(0, from); i + what.length <= file.length; i++) {
            for (int j = 0; j < what.length; j++) {
                if (file[i + j] != what[j]) {
                    continue outer;
                }
            }
            return i;
        }
        return -1;
    }
}
