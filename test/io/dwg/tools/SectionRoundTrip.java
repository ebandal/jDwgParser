package io.dwg.tools;

import java.io.File;
import java.nio.charset.Charset;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import io.dwg.api.DwgDocument;
import io.dwg.api.DwgReader;
import io.dwg.core.io.ByteBufferBitInput;
import io.dwg.core.io.SectionInputStream;
import io.dwg.core.util.DwgStringDecoder;
import io.dwg.core.version.DwgVersion;
import io.dwg.format.common.DwgFileStructureHandler;
import io.dwg.format.common.DwgFileStructureHandlerFactory;
import io.dwg.format.common.FileHeaderFields;
import io.dwg.sections.classes.ClassesSectionParser;
import io.dwg.sections.handles.HandleEntry;
import io.dwg.sections.handles.HandlesSectionParser;
import io.dwg.sections.header.HeaderSectionParser;

/**
 * Writes the header, classes and handles sections of R2004–R2018 files again from the model and
 * compares them with the decompressed sections of the file; shows how the objects section
 * starts and whether the objects follow each other without gaps.
 *
 * <pre>java io.dwg.tools.SectionRoundTrip [file or folder ...]</pre>
 */
public final class SectionRoundTrip {

    public static void main(String[] args) throws Exception {
        List<File> files = new ArrayList<>();
        for (String a : args) {
            ObjectRoundTrip.collect(new File(a), files);
        }
        for (File f : files) {
            byte[] b = Files.readAllBytes(f.toPath());
            String id = b.length < 6 ? "" : new String(b, 0, 6, "US-ASCII");
            DwgVersion v = id.equals("AC1018") ? DwgVersion.R2004 : id.equals("AC1021") ? DwgVersion.R2007
                    : id.equals("AC1024") ? DwgVersion.R2010 : id.equals("AC1027") ? DwgVersion.R2013
                    : id.equals("AC1032") ? DwgVersion.R2018 : null;
            if (v == null) {
                continue;
            }
            DwgFileStructureHandler h = DwgFileStructureHandlerFactory.forVersion(v);
            FileHeaderFields fields = h.readHeader(new ByteBufferBitInput(b));
            Map<String, SectionInputStream> s = h.readSections(new ByteBufferBitInput(b), fields);
            DwgDocument doc = DwgReader.defaultReader().keepEncodings(true).open(b);
            Charset cs = DwgStringDecoder.charsetForDwgCodePage(doc.codePage());
            StringBuilder out = new StringBuilder(f.getName() + " " + v + ":");
            compare(out, "header", s.get("AcDb:Header"),
                    HeaderSectionParser.write(doc.header(), v, doc.sectionEncodings().get("AcDb:Header"), cs));
            try {
                compare(out, "classes", s.get("AcDb:Classes"),
                        ClassesSectionParser.write(doc.customClasses(), v, doc.sectionEncodings().get("AcDb:Classes"), cs));
            } catch (UnsupportedOperationException e) {
                out.append(" classes: ").append(e.getMessage()).append(";");
            }
            List<HandleEntry> entries = doc.handleRegistry().sortedEntries();
            byte[] handles = s.get("AcDb:Handles").rawBytes();
            compare(out, "handles", s.get("AcDb:Handles"),
                    HandlesSectionParser.write(entries, HandlesSectionParser.sectionCounts(handles)));
            byte[] objects = s.get("AcDb:AcDbObjects").rawBytes();
            List<long[]> extents = new ArrayList<>();
            for (HandleEntry e : entries) {
                long[] x = io.dwg.format.r2000.R2000Objects.extent(objects, e.offset());
                if (x != null) {
                    extents.add(x);
                }
            }
            extents.sort((x, y) -> Long.compare(x[0], y[0]));
            long at = extents.isEmpty() ? 0 : extents.get(0)[0];
            int gaps = 0;
            for (long[] x : extents) {
                if (x[0] != at) {
                    gaps++;
                }
                at = x[1];
            }
            out.append(String.format(" objects: start %s first at %x, %d gaps, last ends at %x of %x",
                    hex(objects, 0, (int) Math.min(objects.length, extents.isEmpty() ? 8 : extents.get(0)[0])),
                    extents.isEmpty() ? 0 : extents.get(0)[0], gaps, at, objects.length));
            System.out.println(out);
        }
    }

    /** Whether {@code data} begins with {@code prefix}. */
    private static boolean startsWith(byte[] data, byte[] prefix) {
        if (prefix.length > data.length) {
            return false;
        }
        for (int i = 0; i < prefix.length; i++) {
            if (data[i] != prefix[i]) {
                return false;
            }
        }
        return true;
    }

    static void compare(StringBuilder out, String name, SectionInputStream original, byte[] written) {
        byte[] o = original == null ? null : original.rawBytes();
        if (o == null) {
            out.append(" ").append(name).append(" missing;");
        } else if (java.util.Arrays.equals(o, written)) {
            out.append(" ").append(name).append(" same;");
        } else if (startsWith(o, written)) {
            out.append(" ").append(name).append(" same + ").append(o.length - written.length).append(" bytes ")
                    .append(hex(o, written.length, o.length)).append(";");
        } else {
            out.append(" ").append(name).append(" DIFFER ").append(ObjectRoundTrip.difference(o, written)).append(";");
        }
    }

    static String hex(byte[] b, int from, int to) {
        StringBuilder s = new StringBuilder();
        for (int i = from; i < Math.min(to, from + 24); i++) {
            s.append(String.format("%02x", b[i] & 0xFF));
        }
        return to - from > 24 ? s + "…" : s.toString();
    }
}
