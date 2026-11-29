package io.dwg.tools;

import java.io.File;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

import io.dwg.api.DwgDocument;
import io.dwg.api.DwgReader;
import io.dwg.sections.handles.HandleEntry;

/**
 * Shows how an R2000 file is laid out (spec §3.1): the parts the reader knows of, in file order,
 * and the bytes between them that no part covers.
 *
 * <pre>java io.dwg.tools.R2000Layout [file or folder ...]</pre>
 */
public final class R2000Layout {

    static final byte[] SECOND_HEADER = {(byte) 0xD4, 0x7B, 0x21, (byte) 0xCE, 0x28, (byte) 0x93, (byte) 0x9F,
        (byte) 0xBF, 0x53, 0x24, 0x40, 0x09, 0x12, 0x3C, (byte) 0xAA, 0x01};
    static final byte[] SECOND_HEADER_END = {0x2B, (byte) 0x84, (byte) 0xDE, 0x31, (byte) 0xD7, 0x6C, 0x60,
        0x40, (byte) 0xAC, (byte) 0xDB, (byte) 0xBF, (byte) 0xF6, (byte) 0xED, (byte) 0xC3, 0x55, (byte) 0xFE};

    /** A part of the file: [start, end). */
    public static final class Part {
        public final String name;
        public final long start;
        public final long end;

        Part(String name, long start, long end) {
            this.name = name;
            this.start = start;
            this.end = end;
        }
    }

    public static void main(String[] args) throws Exception {
        List<File> files = new ArrayList<>();
        for (String a : args) {
            ObjectRoundTrip.collect(new File(a), files);
        }
        for (File f : files) {
            byte[] b = Files.readAllBytes(f.toPath());
            String id = b.length < 6 ? "" : new String(b, 0, 6, "US-ASCII");
            if (!id.equals("AC1015") && !id.equals("AC1014") && !id.equals("AC1012")) {
                continue;
            }
            System.out.println("== " + f + " " + id + " (" + b.length + " bytes)");
            List<Part> parts = parts(b);
            long at = 0;
            for (Part p : parts) {
                if (p.start > at) {
                    System.out.printf("   %08x %6d  (not covered) %s%n", at, p.start - at, hex(b, at, p.start));
                } else if (p.start < at) {
                    System.out.printf("   %08x        overlap of %d%n", p.start, at - p.start);
                }
                if (!p.name.equals("object")) {
                    System.out.printf("   %08x %6d  %s%n", p.start, p.end - p.start, p.name);
                }
                at = Math.max(at, p.end);
            }
            if (at < b.length) {
                System.out.printf("   %08x %6d  (not covered, at the end) %s%n", at, b.length - at, hex(b, at, b.length));
            }
        }
    }

    /** The known parts in file order; runs of objects with nothing between them are one part. */
    public static List<Part> parts(byte[] b) throws Exception {
        List<Part> parts = new ArrayList<>();
        int count = le32(b, 0x15);
        long headerEnd = 0x19 + 9L * count + 2 + 16;
        parts.add(new Part("file header, " + count + " locators", 0, headerEnd));
        for (int i = 0; i < count; i++) {
            int at = 0x19 + 9 * i;
            int number = b[at] & 0xFF;
            long seeker = le32(b, at + 1) & 0xFFFFFFFFL;
            long size = le32(b, at + 5) & 0xFFFFFFFFL;
            if (size > 0) {
                parts.add(new Part("locator " + number, seeker, seeker + size));
            }
        }
        long image = le32(b, 0x0D) & 0xFFFFFFFFL;
        if (image > 0 && image + 20 <= b.length) {
            long size = le32(b, (int) image + 16) & 0xFFFFFFFFL;
            parts.add(new Part("image (16 + 4 + size " + size + " + 16)", image, image + 16 + 4 + size + 16));
        }
        int second = find(b, SECOND_HEADER, 0);
        if (second >= 0) {
            int end = find(b, SECOND_HEADER_END, second);
            parts.add(new Part("second header", second, end < 0 ? second + 16 : end + 16));
        }
        DwgDocument doc = DwgReader.defaultReader().open(b);
        List<long[]> objects = new ArrayList<>();
        for (HandleEntry e : doc.handleRegistry().sortedEntries()) {
            int offset = (int) e.offset();
            objects.add(new long[] {offset, offset + ObjectRoundTrip.original(b, offset).length});
        }
        objects.sort((x, y) -> Long.compare(x[0], y[0]));
        long start = -1;
        long end = -1;
        int n = 0;
        for (long[] o : objects) {
            if (start >= 0 && o[0] != end) {
                parts.add(new Part(n + " objects", start, end));
                start = -1;
            }
            if (start < 0) {
                start = o[0];
                n = 0;
            }
            end = o[1];
            n++;
        }
        if (start >= 0) {
            parts.add(new Part(n + " objects", start, end));
        }
        parts.sort((x, y) -> x.start != y.start ? Long.compare(x.start, y.start) : Long.compare(y.end, x.end));
        return parts;
    }

    static int find(byte[] b, byte[] what, int from) {
        outer:
        for (int i = from; i + what.length <= b.length; i++) {
            for (int j = 0; j < what.length; j++) {
                if (b[i + j] != what[j]) {
                    continue outer;
                }
            }
            return i;
        }
        return -1;
    }

    static int le32(byte[] b, int at) {
        return (b[at] & 0xFF) | (b[at + 1] & 0xFF) << 8 | (b[at + 2] & 0xFF) << 16 | (b[at + 3] & 0xFF) << 24;
    }

    static String hex(byte[] b, long from, long to) {
        StringBuilder s = new StringBuilder();
        for (long i = from; i < Math.min(to, from + 24); i++) {
            s.append(String.format("%02x", b[(int) i] & 0xFF));
        }
        return to - from > 24 ? s + "…" : s.toString();
    }
}
