package io.dwg.tools;

import java.io.File;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import io.dwg.core.util.Lz77Decompressor;
import io.dwg.core.util.R2007Crc;
import io.dwg.core.util.R2007Random;
import io.dwg.core.util.ReedSolomon;
import io.dwg.core.util.ReedSolomonDecoder;

/**
 * Checks what an R2007 file says of itself (spec chapter 5, as measured on the samples, see
 * {@link io.dwg.format.r2007.R2007FileLayout}): the file header and its copy (code words, check
 * data, checking sequence, CRCs, file size), both system pages and their copies (code words,
 * CRCs, sizes), each data page (code words of encoding 4 and 1, checksum, CRC). Returns the problems.
 *
 * <pre>java io.dwg.tools.R2007Check [file or folder ...]</pre>
 */
public final class R2007Check {

    public static void main(String[] args) throws Exception {
        List<File> files = new ArrayList<>();
        for (String a : args) {
            ObjectRoundTrip.collect(new File(a), files);
        }
        int ok = 0;
        int checked = 0;
        for (File f : files) {
            byte[] b = Files.readAllBytes(f.toPath());
            if (b.length < 6 || !new String(b, 0, 6, "US-ASCII").equals("AC1021")) {
                continue;
            }
            checked++;
            List<String> p = check(b);
            if (p.isEmpty()) {
                ok++;
            } else {
                System.out.println(f.getName() + ": " + p);
            }
        }
        System.out.println(checked + " R2007 files, " + ok + " without problems");
    }

    public static List<String> check(byte[] b) throws Exception {
        List<String> problems = new ArrayList<>();
        byte[] fields = null;
        for (int at : new int[] {0x80, b.length - 0x400}) {
            byte[] page = Arrays.copyOfRange(b, at, at + 0x400);
            codeWords(problems, "header@" + Integer.toHexString(at), page, 3, ReedSolomon.SYSTEM);
            long[] c = new long[5];
            for (int i = 0; i < 5; i++) {
                c[i] = le64(page, 0x3D8 + 8 * i);
            }
            if (checkData(c[2], c[3])[0] != c[0] || checkData(c[2], c[3])[1] != c[1]) {
                problems.add("header check data");
            }
            byte[] d = ReedSolomonDecoder.deinterleave(page, 3, 239);
            long s0 = le64(d, 8);
            byte[] seq = bytes(s0, rotate(s0, s0));
            if (R2007Crc.normal(R2007Crc.updateSeed1(0, 16), seq, 0, 16) != le64(d, 0)) {
                problems.add("header checking sequence");
            }
            int length = (int) le64(d, 0x18);
            int n = Math.abs(length);
            if (R2007Crc.normal(R2007Crc.updateSeed2(0, n), d, 0x20, n) != le64(d, 0x10)) {
                problems.add("header data CRC");
            }
            byte[] f = length > 0 ? new Lz77Decompressor().decompress(Arrays.copyOfRange(d, 0x20, 0x20 + n), 0x110)
                    : Arrays.copyOfRange(d, 0x20, 0x20 + n);
            byte[] z = f.clone();
            Arrays.fill(z, 0x108, 0x110, (byte) 0);
            if (R2007Crc.normal(R2007Crc.updateSeed2(0, 0x110), z, 0, 0x110) != le64(f, 0x108)) {
                problems.add("header fields CRC");
            }
            fields = f;
        }
        if (!Arrays.equals(Arrays.copyOfRange(b, 0x80, 0x480), Arrays.copyOfRange(b, b.length - 0x400, b.length))) {
            problems.add("header copy differs");
        }
        long crcSeed = le64(fields, 0xF0);
        for (int at : new int[] {0x20, 0xE0, 0xF8}) {
            if (R2007Random.decode(le64(fields, at)) != (crcSeed & 0x3FF)) {
                problems.add("encoded seed at " + Integer.toHexString(at));
            }
        }
        if (le64(fields, 0x08) != b.length) {
            problems.add("file size");
        }
        // the page map
        long pmAt = 0x480 + le64(fields, 0x38);
        byte[] pm = system(problems, "page map", b, pmAt, le64(fields, 0x50), le64(fields, 0x58), le64(fields, 0x18),
                le64(fields, 0x10), le64(fields, 0x80), crcSeed);
        Map<Long, long[]> where = new HashMap<>();
        long at = 0x480;
        for (int p = 0; p + 16 <= pm.length; p += 16) {
            where.put(le64(pm, p + 8), new long[] {at, le64(pm, p)});
            at += le64(pm, p);
        }
        if (le64(fields, 0x48) + 0x480 != at || at + 0x400 != b.length) {
            problems.add("pages end at " + Long.toHexString(at));
        }
        if (le64(fields, 0x60) != pm.length / 16) {
            problems.add("page count");
        }
        long[] sm = where.get(le64(fields, 0xC0));
        byte[] map = system(problems, "section map", b, sm[0], le64(fields, 0xB0), le64(fields, 0xC8), le64(fields, 0xD8),
                le64(fields, 0xD0), le64(fields, 0xA8), crcSeed);
        long[] sm2 = where.get(le64(fields, 0xB8));
        if (!Arrays.equals(Arrays.copyOfRange(b, (int) sm[0], (int) (sm[0] + sm[1])), Arrays.copyOfRange(b, (int) sm2[0], (int) (sm2[0] + sm2[1])))) {
            problems.add("section map copy differs");
        }
        // the data pages
        int p = 0;
        while (p + 64 <= map.length) {
            long encoding = le64(map, p + 48);
            long count = le64(map, p + 56);
            long nameLength = le64(map, p + 32);
            p += 64 + (int) nameLength;
            for (long i = 0; i < count; i++, p += 56) {
                long id = le64(map, p + 16);
                long uncompressed = le64(map, p + 24);
                long compressed = le64(map, p + 32);
                long[] w = where.get(id);
                if (w == null) {
                    problems.add("page " + id + " not in the page map");
                    continue;
                }
                byte[] page = Arrays.copyOfRange(b, (int) w[0], (int) (w[0] + w[1]));
                int blocks = (int) ((((compressed + 7) & -8L) + 250) / 251);
                if (encoding == 4) {
                    codeWords(problems, "page " + id, page, blocks, ReedSolomon.DATA);
                } else if (encoding == 1) {
                    // the data, then the parity of each code word; the last one filled from the padding table
                    int aligned = (int) ((compressed + 7) & -8L);
                    byte[] padding = new R2007Random(le64(fields, 0x100)).padding();
                    byte[] cw = Arrays.copyOf(page, blocks * 251);
                    for (int j = aligned; j < cw.length; j++) {
                        cw[j] = padding[(j - aligned) % padding.length];
                    }
                    int bad = 0;
                    for (int k = 0; k < blocks; k++) {
                        if (!Arrays.equals(ReedSolomon.DATA.parity(cw, k * 251),
                                Arrays.copyOfRange(page, aligned + 4 * k, aligned + 4 * k + 4))) {
                            bad++;
                        }
                    }
                    if (bad > 0) {
                        problems.add("page " + id + " (encoding 1): " + bad + " of " + blocks + " code words");
                    }
                }
                byte[] data = encoding == 1 ? Arrays.copyOf(page, (int) compressed) : ReedSolomonDecoder.deinterleave(page, blocks, 251);
                byte[] stored = Arrays.copyOf(data, (int) compressed);
                byte[] plain = compressed < uncompressed ? new Lz77Decompressor().decompress(stored, (int) uncompressed) : stored;
                if (R2007Crc.checksum(crcSeed, plain, 0, plain.length) != le64(map, p + 40)) {
                    problems.add("page " + id + " checksum");
                }
                if (R2007Crc.mirrored(R2007Crc.updateSeed1(crcSeed, stored.length), stored, 0, stored.length) != le64(map, p + 48)) {
                    problems.add("page " + id + " CRC");
                }
            }
        }
        return problems;
    }

    private static byte[] system(List<String> problems, String what, byte[] b, long at, long compressed, long size,
                                 long repeat, long crcStored, long crcPlain, long crcSeed) throws Exception {
        long aligned = (compressed + 7) & -8L;
        int blocks = (int) ((aligned * repeat + 238) / 239);
        byte[] encoded = Arrays.copyOfRange(b, (int) at, (int) at + blocks * 255);
        codeWords(problems, what, encoded, blocks, ReedSolomon.SYSTEM);
        byte[] data = ReedSolomonDecoder.deinterleave(encoded, blocks, 239);
        byte[] stored = Arrays.copyOf(data, (int) compressed);
        if (R2007Crc.mirrored(R2007Crc.updateSeed1(crcSeed, stored.length), stored, 0, stored.length) != crcStored) {
            problems.add(what + " CRC of the stored data");
        }
        byte[] plain = compressed < size ? new Lz77Decompressor().decompress(stored, (int) size) : Arrays.copyOf(stored, (int) size);
        if (R2007Crc.mirrored(R2007Crc.updateSeed1(crcSeed, plain.length), plain, 0, plain.length) != crcPlain) {
            problems.add(what + " CRC");
        }
        return plain;
    }

    /** The parity of {@code blocks} interleaved code words. */
    private static void codeWords(List<String> problems, String what, byte[] b, int blocks, ReedSolomon rs) {
        int bad = 0;
        for (int k = 0; k < blocks; k++) {
            byte[] data = new byte[rs.k];
            byte[] parity = new byte[ReedSolomon.N - rs.k];
            for (int j = 0; j < ReedSolomon.N; j++) {
                byte v = j * blocks + k < b.length ? b[j * blocks + k] : 0;
                if (j < rs.k) {
                    data[j] = v;
                } else {
                    parity[j - rs.k] = v;
                }
            }
            if (!Arrays.equals(rs.parity(data, 0), parity)) {
                bad++;
            }
        }
        if (bad > 0) {
            problems.add(what + ": " + bad + " of " + blocks + " code words");
        }
    }

    /** The normal and mirrored CRC of the check data (§5.2.1.1.5). */
    private static long[] checkData(long r1, long r2) {
        long[] nb = new long[8];
        nb[0] = rotate(r1, r2);
        nb[1] = rotate(nb[0], nb[0]);
        nb[2] = rotate(r2, nb[1]);
        nb[3] = rotate(nb[2], nb[2]);
        nb[4] = rotate(r1, nb[3]);
        nb[5] = rotate(nb[4], nb[4]);
        nb[6] = rotate(nb[5], nb[5]);
        nb[7] = rotate(nb[6], nb[6]);
        long normal = R2007Crc.normal(~r2, bytes(nb), 0, 64);
        long[] mb = {rotate(r1, r2), 0, 0, 0, 0, 0, 0, 0};
        mb[1] = rotate(normal, mb[0]);
        mb[2] = rotate(r2, mb[1]);
        mb[3] = rotate(normal, mb[2]);
        mb[4] = rotate(r1, mb[3]);
        mb[5] = rotate(normal, mb[4]);
        mb[6] = rotate(r2, mb[5]);
        mb[7] = rotate(mb[6], mb[6]);
        return new long[] {normal, R2007Crc.mirrored(~r1, bytes(mb), 0, 64)};
    }

    private static long rotate(long value, long control) {
        int shift = (int) (control & 0x1F);
        return shift == 0 ? value : (value << shift) | (value >>> (64 - shift));
    }

    private static byte[] bytes(long... values) {
        byte[] b = new byte[8 * values.length];
        for (int i = 0; i < values.length; i++) {
            for (int k = 0; k < 8; k++) {
                b[8 * i + k] = (byte) (values[i] >>> (8 * k));
            }
        }
        return b;
    }

    private static long le64(byte[] b, int at) {
        long v = 0;
        for (int i = 7; i >= 0; i--) {
            v = v << 8 | (b[at + i] & 0xFF);
        }
        return v;
    }
}
