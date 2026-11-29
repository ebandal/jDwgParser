package io.dwg.tools;

import java.io.File;
import java.nio.charset.Charset;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import io.dwg.api.DwgDocument;
import io.dwg.api.DwgReader;
import io.dwg.core.util.DwgStringDecoder;
import io.dwg.core.version.DwgVersion;
import io.dwg.sections.header.HeaderSectionParser;

/**
 * Writes the parts of R13–R2018 files again (R2004+: the whole file only), each from the model, and compares them with the bytes of
 * the file (doc/records/design-version-neutral-model.md, stage 2): per part, in how many files it
 * came out the same.
 *
 * <pre>java io.dwg.tools.FileRoundTrip [file or folder ...]</pre>
 */
public final class FileRoundTrip {

    /** Counts of one part. */
    public static final class Tally {
        public int same;
        public int differ;
        public int failed;
        final List<String> examples = new ArrayList<>();
    }

    public final Map<String, Tally> byPart = new TreeMap<>();
    /** Only files of this version, or all of R13–R2000 when null (R2004+ files only when asked for). */
    public DwgVersion only = DwgVersion.R2000;
    public int files;

    public static void main(String[] args) throws Exception {
        List<File> files = new ArrayList<>();
        for (String a : args) {
            ObjectRoundTrip.collect(new File(a), files);
        }
        FileRoundTrip run = new FileRoundTrip();
        run.only = System.getProperty("dwg.version") == null ? DwgVersion.R2000
                : System.getProperty("dwg.version").equals("all") ? null : DwgVersion.valueOf(System.getProperty("dwg.version"));
        for (File f : files) {
            run.check(f);
        }
        run.print();
    }

    public boolean check(File f) throws Exception {
        byte[] b = Files.readAllBytes(f.toPath());
        String id = b.length < 6 ? "" : new String(b, 0, 6, "US-ASCII");
        DwgVersion version = id.equals("AC1015") ? DwgVersion.R2000 : id.equals("AC1014") ? DwgVersion.R14
                : id.equals("AC1012") ? DwgVersion.R13 : id.equals("AC1018") ? DwgVersion.R2004
                : id.equals("AC1021") ? DwgVersion.R2007 : id.equals("AC1024") ? DwgVersion.R2010 : id.equals("AC1027") ? DwgVersion.R2013
                : id.equals("AC1032") ? DwgVersion.R2018 : null;
        if (version == null || (only != null && version != only) || (only == null && version.from(DwgVersion.R2004))) {
            return false;
        }
        files++;
        DwgDocument doc = DwgReader.defaultReader().keepEncodings(true).open(b);
        Charset charset = DwgStringDecoder.charsetForDwgCodePage(doc.codePage());
        if (version.from(DwgVersion.R2004)) {
            io.dwg.api.DwgFileWriter writer = new io.dwg.api.DwgFileWriter(version);
            compare(f, "whole file", b, new long[] {0, b.length}, () -> writer.write(doc));
            if (!writer.leftOut().isEmpty()) {
                example(byPart.get("whole file"), f.getName() + " left out " + writer.leftOut());
            }
            return true;
        }
        long[] header = locator(b, 0);
        compare(f, "header variables", b, header, () ->
                HeaderSectionParser.write(doc.header(), version,
                        doc.sectionEncodings().get("AcDb:Header"), charset));
        compare(f, "classes", b, locator(b, 1), () ->
                io.dwg.sections.classes.ClassesSectionParser.write(doc.customClasses(), version,
                        doc.sectionEncodings().get("AcDb:Classes"), charset));
        compare(f, "object map", b, locator(b, 2), () ->
                io.dwg.sections.handles.HandlesSectionParser.write(doc.handleRegistry().sortedEntries(),
                        doc.fileLayout() == null ? null : doc.fileLayout().objectMapSections()));
        io.dwg.api.DwgFileWriter writer = new io.dwg.api.DwgFileWriter(version);
        compare(f, "whole file", b, new long[] {0, b.length}, () -> writer.write(doc));
        if (!writer.leftOut().isEmpty()) {
            example(byPart.get("whole file"), f.getName() + " left out " + writer.leftOut());
        }
        return true;
    }

    interface Part {
        byte[] write() throws Exception;
    }

    private void compare(File f, String name, byte[] file, long[] at, Part part) {
        Tally t = byPart.computeIfAbsent(name, k -> new Tally());
        byte[] original = Arrays.copyOfRange(file, (int) at[0], (int) (at[0] + at[1]));
        byte[] written;
        try {
            written = part.write();
        } catch (Exception | Error e) {
            t.failed++;
            example(t, f.getName() + ": " + e);
            return;
        }
        if (Arrays.equals(original, written)) {
            t.same++;
        } else {
            t.differ++;
            example(t, f.getName() + ": " + ObjectRoundTrip.difference(original, written));
        }
    }

    private static void example(Tally t, String s) {
        if (t.examples.size() < 4) {
            t.examples.add(s);
        }
    }

    /** Seeker and size of section-locator record {@code number}, {0, 0} when there is none. */
    static long[] locator(byte[] b, int number) {
        int count = R2000Layout.le32(b, 0x15);
        for (int i = 0; i < count; i++) {
            int at = 0x19 + 9 * i;
            if ((b[at] & 0xFF) == number) {
                return new long[] {R2000Layout.le32(b, at + 1) & 0xFFFFFFFFL, R2000Layout.le32(b, at + 5) & 0xFFFFFFFFL};
            }
        }
        return new long[] {0, 0};
    }

    public void print() {
        System.out.printf("%d files%n%-24s %6s %6s %6s%n", files, "part", "same", "differ", "failed");
        for (Map.Entry<String, Tally> e : byPart.entrySet()) {
            Tally t = e.getValue();
            System.out.printf("%-24s %6d %6d %6d%n", e.getKey(), t.same, t.differ, t.failed);
            for (String x : t.examples) {
                System.out.println("      " + x);
            }
        }
    }
}
