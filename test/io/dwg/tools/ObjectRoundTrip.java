package io.dwg.tools;

import java.io.File;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import io.dwg.api.DwgDocument;
import io.dwg.api.DwgReader;
import io.dwg.core.io.EncodingRecord;
import io.dwg.core.util.DwgStringDecoder;
import io.dwg.core.version.DwgVersion;
import io.dwg.entities.DwgObject;
import io.dwg.entities.concrete.DwgAppId;
import io.dwg.sections.handles.HandleEntry;
import io.dwg.sections.objects.ObjectEncoder;
import io.dwg.sections.objects.ObjectWriteContext;

/**
 * Writes every object of R13–R2018 files again (in their version) with {@link ObjectEncoder} and compares the bytes
 * with those in the file: per object type, how many came out the same, how many differ (with
 * the first places), and how many cannot be written yet.
 *
 * <pre>java io.dwg.tools.ObjectRoundTrip [file or folder ...]</pre>
 * Without arguments it reads the R2000 files of the samples folder.
 */
public final class ObjectRoundTrip {

    /** Counts of one object type. */
    public static final class Tally {
        public int same;
        public int differ;
        public int unsupported;
        public int failed;
        public final List<String> examples = new ArrayList<>();
    }

    /** Only files of this version, or all of R13–R2018 when null. */
    public DwgVersion only = DwgVersion.R2000;

    /** Results by type name. */
    public final Map<String, Tally> byType = new TreeMap<>();
    public int files;

    public static void main(String[] args) throws Exception {
        List<File> files = new ArrayList<>();
        if (args.length == 0) {
            args = new String[] {new File(System.getProperty("dwg.samples", "samples")).getPath()};
        }
        for (String a : args) {
            collect(new File(a), files);
        }
        ObjectRoundTrip run = new ObjectRoundTrip();
        run.only = System.getProperty("dwg.version") == null ? DwgVersion.R2000
                : System.getProperty("dwg.version").equals("all") ? null : DwgVersion.valueOf(System.getProperty("dwg.version"));
        for (File f : files) {
            run.check(f);
        }
        run.print();
    }

    public static void collect(File f, List<File> out) {
        if (f.isDirectory()) {
            File[] children = f.listFiles();
            if (children != null) {
                java.util.Arrays.sort(children);
                for (File c : children) {
                    collect(c, out);
                }
            }
        } else if (f.getName().toLowerCase().endsWith(".dwg")) {
            out.add(f);
        }
    }

    /** Checks one file; files that are not R2000 are skipped. Returns whether it was checked. */
    public boolean check(File f) throws Exception {
        byte[] bytes = Files.readAllBytes(f.toPath());
        String id = bytes.length < 6 ? "" : new String(bytes, 0, 6, "US-ASCII");
        DwgVersion version = id.equals("AC1015") ? DwgVersion.R2000 : id.equals("AC1014") ? DwgVersion.R14
                : id.equals("AC1012") ? DwgVersion.R13 : id.equals("AC1018") ? DwgVersion.R2004
                : id.equals("AC1021") ? DwgVersion.R2007 : id.equals("AC1024") ? DwgVersion.R2010
                : id.equals("AC1027") ? DwgVersion.R2013 : id.equals("AC1032") ? DwgVersion.R2018 : null;
        if (version == null || (only != null && version != only)) {
            return false;
        }
        DwgDocument doc = DwgReader.defaultReader().keepEncodings(true).open(bytes);
        if (version.from(DwgVersion.R2004)) {
            bytes = objectsSection(bytes, version);     // the offsets are within the objects section
        }
        files++;
        Map<String, Long> applications = new HashMap<>();
        for (DwgAppId app : doc.objects(DwgAppId.class)) {
            applications.put(app.name(), app.handle());
        }
        ObjectWriteContext context = new ObjectWriteContext(applications, doc.codePage(),
                DwgStringDecoder.charsetForDwgCodePage(doc.codePage()));
        ObjectEncoder encoder = new ObjectEncoder(doc.classRegistry());
        for (HandleEntry entry : doc.handleRegistry().sortedEntries()) {
            DwgObject o = doc.objectMap().get(entry.handle());
            if (o == null) {
                continue;
            }
            Tally t = byType.computeIfAbsent(o.objectType().name(), k -> new Tally());
            if (!encoder.writes(o)) {
                t.unsupported++;
                continue;
            }
            byte[] original = original(bytes, (int) entry.offset(), version.from(DwgVersion.R2010));
            EncodingRecord record = doc.encodings().get(entry.handle());
            byte[] written;
            try {
                written = encoder.encode(o, version, record, context);
            } catch (Exception e) {
                t.failed++;
                example(t, f.getName() + " " + Long.toHexString(o.handle()) + ": " + e);
                continue;
            }
            if (java.util.Arrays.equals(original, written)) {
                t.same++;
            } else {
                t.differ++;
                example(t, f.getName() + " " + Long.toHexString(o.handle()) + ": " + difference(original, written));
            }
        }
        return true;
    }

    /** The decompressed objects section of an R2004+ file. */
    public static byte[] objectsSection(byte[] file, DwgVersion version) throws Exception {
        io.dwg.format.common.DwgFileStructureHandler h = io.dwg.format.common.DwgFileStructureHandlerFactory.forVersion(version);
        io.dwg.format.common.FileHeaderFields fields = h.readHeader(new io.dwg.core.io.ByteBufferBitInput(file));
        Map<String, io.dwg.core.io.SectionInputStream> s = h.readSections(new io.dwg.core.io.ByteBufferBitInput(file), fields);
        io.dwg.core.io.SectionInputStream o = s.get("AcDb:AcDbObjects");
        return o.rawBytes();
    }

    private static void example(Tally t, String s) {
        if (t.examples.size() < 4) {
            t.examples.add(s);
        }
    }

    /** The bytes of the object at {@code offset}: MS size, that many bytes, the CRC. */
    static byte[] original(byte[] file, int offset) {
        return original(file, offset, false);
    }

    /**
     * The bytes of the object at {@code offset}: MS size, (R2010+, {@code handleSize}) the MC size
     * of the handle stream, that many bytes, the CRC.
     */
    public static byte[] original(byte[] file, int offset, boolean handleSize) {
        int pos = offset;
        int size = 0;
        int shift = 0;
        int word;
        do {
            word = (file[pos] & 0xFF) | (file[pos + 1] & 0xFF) << 8;
            pos += 2;
            size |= (word & 0x7FFF) << shift;
            shift += 15;
        } while ((word & 0x8000) != 0);
        if (handleSize) {
            while ((file[pos++] & 0x80) != 0) {
                // the bytes of the MC
            }
        }
        int end = Math.min(file.length, pos + size + 2);
        return java.util.Arrays.copyOfRange(file, offset, end);
    }

    public static String difference(byte[] a, byte[] b) {
        int n = Math.min(a.length, b.length);
        for (int i = 0; i < n; i++) {
            if (a[i] != b[i]) {
                int bit = Integer.numberOfLeadingZeros((a[i] ^ b[i]) & 0xFF) - 24;
                return "length " + a.length + " vs " + b.length + ", first difference at byte " + i + " bit " + bit
                        + " (" + hex(a, i) + " | " + hex(b, i) + ")";
            }
        }
        return "length " + a.length + " vs " + b.length + " (one is a prefix of the other)";
    }

    private static String hex(byte[] b, int at) {
        StringBuilder s = new StringBuilder();
        for (int i = Math.max(0, at - 2); i < Math.min(b.length, at + 6); i++) {
            s.append(String.format("%02x", b[i] & 0xFF));
            if (i == at - 1) {
                s.append('>');
            }
        }
        return s.toString();
    }

    public void print() {
        int same = 0;
        int differ = 0;
        int unsupported = 0;
        int failed = 0;
        System.out.printf("%d files%n%-24s %8s %8s %8s %8s%n", files, "type", "same", "differ", "failed", "not yet");
        for (Map.Entry<String, Tally> e : byType.entrySet()) {
            Tally t = e.getValue();
            System.out.printf("%-24s %8d %8d %8d %8d%n", e.getKey(), t.same, t.differ, t.failed, t.unsupported);
            for (String x : t.examples) {
                System.out.println("      " + x);
            }
            same += t.same;
            differ += t.differ;
            unsupported += t.unsupported;
            failed += t.failed;
        }
        System.out.printf("%-24s %8d %8d %8d %8d%n", "all", same, differ, failed, unsupported);
    }
}
