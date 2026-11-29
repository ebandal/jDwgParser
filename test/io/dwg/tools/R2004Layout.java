package io.dwg.tools;

import java.io.File;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

/**
 * Shows how an R2004-family file is laid out (spec §4): the file header data, the section page
 * map, the section map, and per page its header and what lies between it and the next page.
 *
 * <pre>java io.dwg.tools.R2004Layout [file or folder ...]</pre>
 */
public final class R2004Layout {

    public static void main(String[] args) throws Exception {
        List<File> files = new ArrayList<>();
        for (String a : args) {
            ObjectRoundTrip.collect(new File(a), files);
        }
        for (File f : files) {
            byte[] b = Files.readAllBytes(f.toPath());
            String id = b.length < 6 ? "" : new String(b, 0, 6, "US-ASCII");
            if (!id.equals("AC1018") && !id.equals("AC1024") && !id.equals("AC1027") && !id.equals("AC1032")) {
                continue;
            }
            System.out.println("== " + f + " " + id + " (" + b.length + " bytes)");
            dump(b);
        }
    }

    static void dump(byte[] b) throws Exception {
        System.out.println("   plain 0x00-0x80: " + hex(b, 0, 0x80));
        byte[] h = decrypt(b, 0x80);
        System.out.println("   header data: " + hex(h, 0, 0x6C));
        String[] names = {"0x0C", "0x10", "0x14", "0x18", "root gap 0x1C", "left gap 0x20", "right gap 0x24",
            "unknown 0x28", "last page id 0x2C", "last page end 0x30(8)", "second header 0x38(8)", "gap amount 0x40",
            "page amount 0x44", "0x48", "0x4C", "0x50", "page map id 0x54", "page map addr 0x58(8)", "section map id 0x60",
            "page array size 0x64", "gap array size 0x68"};
        int[] at = {0x0C, 0x10, 0x14, 0x18, 0x1C, 0x20, 0x24, 0x28, 0x2C, 0x30, 0x38, 0x40, 0x44, 0x48, 0x4C, 0x50, 0x54,
            0x58, 0x5C, 0x60, 0x64};
        StringBuilder s = new StringBuilder("  ");
        for (int i = 0; i < at.length; i++) {
            boolean wide = names[i].endsWith("(8)");
            long v = wide ? le64(h, at[i]) : le32(h, at[i]) & 0xFFFFFFFFL;
            s.append(String.format(" [%x]=%x", at[i], v));
        }
        System.out.println(s);
        System.out.println("   0x100-0x14 .. 0x100: " + hex(b, 0xEC, 0x100) + (java.util.Arrays.equals(java.util.Arrays.copyOfRange(b, 0xEC, 0x100), java.util.Arrays.copyOfRange(magic(0x100), 0xEC, 0x100)) ? " = magic[ec..100]" : " not magic"));
        System.out.println("   plain 0x2c-0x80: " + hex(b, 0x2C, 0x5C) + " " + hex(b, 0x5C, 0x80));
        long pageMapAddr = le64(h, 0x54) + 0x100;
        int[] pm = systemPageHeader(b, (int) pageMapAddr);
        System.out.printf("   page map at %x: type %x dsize %x csize %x ctype %x checksum %x%n", pageMapAddr,
                pm[0], pm[1], pm[2], pm[3], pm[4]);
        byte[] map = page(b, (int) pageMapAddr);
        long address = 0x100;
        List<long[]> pages = new ArrayList<>();
        for (int p = 0; p + 8 <= map.length; ) {
            int number = le32(map, p);
            int size = le32(map, p + 4);
            p += 8;
            String extra = "";
            if (number < 0) {
                extra = String.format(" gap parent %d left %d right %d %d", le32(map, p), le32(map, p + 4), le32(map, p + 8),
                        le32(map, p + 12));
                p += 16;
            }
            pages.add(new long[] {number, size, address});
            System.out.printf("     page %d size %x at %x%s%n", number, size, address, extra);
            address += size;
        }
        System.out.printf("   page map entries end at %x, file length %x%n", address, b.length);
        for (long[] pg : pages) {
            int a = (int) pg[2];
            if (a + 32 > b.length) {
                continue;
            }
            int mask = 0x4164536b ^ a;
            int[] d = new int[8];
            for (int k = 0; k < 8; k++) {
                d[k] = le32(b, a + 4 * k) ^ mask;
            }
            if (d[0] == 0x4163043b) {
                int end = a + 32 + d[2];
                int dataSum = checksum(0, b, a + 32, d[2]);
                try {
                    byte[] plain = new io.dwg.core.util.R2004Lz77Decompressor().decompress(java.util.Arrays.copyOfRange(b, a + 32, a + 32 + d[2]), 0x7400);
                    boolean zeros = true;
                    for (byte x : plain) { if (x != 0) { zeros = false; break; } }
                    System.out.printf("       plain length %x%s%n", plain.length, zeros ? " ALL ZERO" : "");
                } catch (Exception e) {
                    System.out.println("       plain: " + e);
                }
                byte[] hd = new byte[32];
                for (int k = 0; k < 8; k++) {
                    int v = k == 6 ? 0 : d[k];
                    hd[4 * k] = (byte) v; hd[4 * k + 1] = (byte) (v >> 8); hd[4 * k + 2] = (byte) (v >> 16); hd[4 * k + 3] = (byte) (v >> 24);
                }
                int headSum = checksum(dataSum, hd, 0, 32);
                System.out.printf("       checks: data %x %s, header %x %s%n", dataSum, dataSum == d[6] ? "= [18]" : dataSum == d[5] ? "= [14]" : dataSum == d[7] ? "= [1c]" : "no",
                        headSum, headSum == d[6] ? "= [18]" : "no");
                System.out.printf("     data page %d at %x: section %d csize %x psize %x start %x hcheck %x dcheck %x unk %x;"
                        + " %d bytes after data: %s%n", pg[0], a, d[1], d[2], d[3], d[4], d[5], d[6], d[7],
                        a + pg[1] - end, padding(b, end, (int) (a + pg[1])));
            } else {
                int[] sp = systemPageHeader(b, a);
                int end = a + 20 + sp[2];
                byte[] hd = java.util.Arrays.copyOfRange(b, a, a + 20);
                hd[16] = hd[17] = hd[18] = hd[19] = 0;
                int hfirst = checksum(checksum(0, hd, 0, 20), b, a + 20, sp[2]);
                int dfirst = checksum(checksum(0, b, a + 20, sp[2]), hd, 0, 20);
                System.out.printf("       syscheck: %s%n", hfirst == sp[4] ? "header first" : dfirst == sp[4] ? "data first" : "neither");
                System.out.printf("     system page %d at %x: type %x dsize %x csize %x ctype %x check %x; after: %s%n", pg[0], a,
                        sp[0], sp[1], sp[2], sp[3], sp[4], hex(b, end, (int) Math.min(b.length, a + pg[1])));
            }
        }
        int mapId = le32(h, 0x5C);
        for (long[] pg : pages) {
            if (pg[0] == mapId) {
                byte[] sm = page(b, (int) pg[2]);
                System.out.printf("   section map: %d descriptions, %x %x %x %x%n", le32(sm, 0), le32(sm, 4), le32(sm, 8),
                        le32(sm, 12), le32(sm, 16));
                int p = 20;
                for (int i = 0; i < le32(sm, 0); i++) {
                    int count = le32(sm, p + 8);
                    int nameEnd = p + 0x20;
                    while (sm[nameEnd] != 0) {
                        nameEnd++;
                    }
                    System.out.printf("     %-20s size %x pages %d max %x unk %x compressed %d id %d encrypted %d name-tail %s%n",
                            new String(sm, p + 0x20, nameEnd - p - 0x20, "US-ASCII"), le64(sm, p), count, le32(sm, p + 12),
                            le32(sm, p + 16), le32(sm, p + 20), le32(sm, p + 24), le32(sm, p + 28),
                            allZero(sm, nameEnd, p + 0x60) ? "zeros" : hex(sm, nameEnd, p + 0x60));
                    p += 0x60;
                    for (int k = 0; k < count; k++) {
                        System.out.printf("        page %d csize %x start %x%n", le32(sm, p), le32(sm, p + 4), le64(sm, p + 8));
                        p += 16;
                    }
                }
                System.out.printf("   section map ends at %x of %x%n", p, sm.length);
            }
        }
        long second = le64(h, 0x34);
        if (second > 0 && second + 0x6C <= b.length) {
            byte[] h2 = decrypt(b, (int) second);
            System.out.println("   second header at " + Long.toHexString(second) + (java.util.Arrays.equals(h, h2) ? " = first"
                    : ": " + hex(h2, 0, 0x6C)) + "; after it: " + hex(b, (int) second + 0x6C, b.length));
        }
    }

    static int checksum(int seed, byte[] b, int at, int size) {
        long sum1 = seed & 0xFFFF;
        long sum2 = (seed >>> 16) & 0xFFFF;
        while (size != 0) {
            int chunk = Math.min(0x15B0, size);
            size -= chunk;
            for (int i = 0; i < chunk; i++) {
                sum1 += b[at++] & 0xFF;
                sum2 += sum1;
            }
            sum1 %= 0xFFF1;
            sum2 %= 0xFFF1;
        }
        return (int) ((sum2 << 16) | (sum1 & 0xFFFF));
    }

    static String padding(byte[] b, int from, int to) {
        byte[] magic = magic(0x100);
        // the filling: bytes of the magic sequence; at which offset of it they start
        for (int start = 0; start < 0x100; start++) {
            boolean ok = true;
            for (int i = from; i < to && ok; i++) {
                ok = start + i - from < magic.length && b[i] == magic[start + i - from];
            }
            if (ok) {
                return to == from ? "none" : "magic from " + Integer.toHexString(start);
            }
        }
        return hex(b, from, to);
    }

    static byte[] magic(int n) {
        byte[] out = new byte[n];
        int seed = 1;
        for (int i = 0; i < n; i++) {
            seed = seed * 0x343FD + 0x269EC3;
            out[i] = (byte) (seed >>> 16);
        }
        return out;
    }

    static byte[] decrypt(byte[] b, int at) {
        byte[] m = magic(0x6C);
        byte[] out = new byte[0x6C];
        for (int i = 0; i < out.length; i++) {
            out[i] = (byte) (b[at + i] ^ m[i]);
        }
        return out;
    }

    static int[] systemPageHeader(byte[] b, int at) {
        return new int[] {le32(b, at), le32(b, at + 4), le32(b, at + 8), le32(b, at + 12), le32(b, at + 16)};
    }

    static byte[] page(byte[] b, int at) throws Exception {
        int[] h = systemPageHeader(b, at);
        byte[] data = java.util.Arrays.copyOfRange(b, at + 20, at + 20 + h[2]);
        return h[3] == 2 ? new io.dwg.core.util.R2004Lz77Decompressor().decompress(data, h[1]) : data;
    }

    static boolean allZero(byte[] b, int from, int to) {
        for (int i = from; i < to; i++) {
            if (b[i] != 0) {
                return false;
            }
        }
        return true;
    }

    static int le32(byte[] b, int at) {
        return (b[at] & 0xFF) | (b[at + 1] & 0xFF) << 8 | (b[at + 2] & 0xFF) << 16 | (b[at + 3] & 0xFF) << 24;
    }

    static long le64(byte[] b, int at) {
        return (le32(b, at) & 0xFFFFFFFFL) | (long) le32(b, at + 4) << 32;
    }

    static String hex(byte[] b, int from, int to) {
        StringBuilder s = new StringBuilder();
        for (int i = from; i < Math.min(to, from + 48); i++) {
            s.append(String.format("%02x", b[i] & 0xFF));
        }
        return to - from > 48 ? s + "… (" + (to - from) + ")" : s.toString();
    }
}
