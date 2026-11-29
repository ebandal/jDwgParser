package io.dwg.tools;

import java.io.File;
import java.nio.charset.Charset;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import io.dwg.api.DwgDocument;
import io.dwg.api.DwgReader;
import io.dwg.api.R2000FileWriter;
import io.dwg.core.util.DwgStringDecoder;
import io.dwg.core.version.DwgVersion;
import io.dwg.entities.DwgObject;
import io.dwg.entities.concrete.DwgAppId;
import io.dwg.sections.header.HeaderSectionParser;
import io.dwg.sections.objects.EntityChains;
import io.dwg.sections.objects.ObjectEncoder;
import io.dwg.sections.objects.ObjectWriteContext;

/**
 * Writes R2000 files read without their layout and encodings (so with the standard layout and
 * the shortest forms), reads the result and compares the two drawings: the same objects, each
 * with the same values (both written without a record give the same bytes), the same header
 * variables, no new read issues; and the result written again gives the same file.
 *
 * <pre>java io.dwg.tools.StandardLayoutRoundTrip [file or folder ...]</pre>
 */
public final class StandardLayoutRoundTrip {

    public int files;
    public int same;
    public final List<String> problems = new ArrayList<>();

    public static void main(String[] args) throws Exception {
        List<File> files = new ArrayList<>();
        for (String a : args) {
            ObjectRoundTrip.collect(new File(a), files);
        }
        StandardLayoutRoundTrip run = new StandardLayoutRoundTrip();
        for (File f : files) {
            run.check(f);
        }
        System.out.println(run.files + " R2000 files, " + run.same + " with the same drawing");
        run.problems.forEach(p -> System.out.println("   " + p));
    }

    public void check(File f) throws Exception {
        byte[] b = Files.readAllBytes(f.toPath());
        if (b.length < 6 || !new String(b, 0, 6, "US-ASCII").equals("AC1015")) {
            return;
        }
        files++;
        String name = f.getName();
        DwgDocument doc = DwgReader.defaultReader().open(b);
        R2000FileWriter writer = new R2000FileWriter();
        byte[] written;
        try {
            written = writer.write(doc);
        } catch (Exception e) {
            problems.add(name + ": " + e);
            return;
        }
        if (!writer.leftOut().isEmpty()) {
            problems.add(name + ": left out " + writer.leftOut());
        }
        DwgDocument again = DwgReader.defaultReader().keepEncodings(true).open(written);
        int before = problems.size();
        if (again.issues().size() > doc.issues().size()) {
            problems.add(name + ": read issues " + doc.issues().size() + " -> " + again.issues());
        }
        if (doc.objectMap().size() != again.objectMap().size()) {
            problems.add(name + ": objects " + doc.objectMap().size() + " -> " + again.objectMap().size());
        }
        Map<Long, byte[]> a = canonical(doc);
        Map<Long, byte[]> c = canonical(again);
        int differ = 0;
        String first = null;
        for (Map.Entry<Long, byte[]> e : a.entrySet()) {
            byte[] other = c.get(e.getKey());
            if (other == null || !Arrays.equals(e.getValue(), other)) {
                differ++;
                if (first == null) {
                    first = doc.objectMap().get(e.getKey()).objectType() + " " + Long.toHexString(e.getKey());
                }
            }
        }
        if (differ > 0) {
            problems.add(name + ": " + differ + " objects with other values, e.g. " + first);
        }
        Charset cs = DwgStringDecoder.charsetForDwgCodePage(doc.codePage());
        if (!Arrays.equals(HeaderSectionParser.write(doc.header(), DwgVersion.R2000, null, cs),
                HeaderSectionParser.write(again.header(), DwgVersion.R2000, null, cs))) {
            problems.add(name + ": header variables differ");
        }
        if (!Arrays.equals(written, new R2000FileWriter().write(again))) {
            problems.add(name + ": writing again gives other bytes");
        }
        if (problems.size() == before) {
            same++;
        }
    }

    /** Each object written without a record, by handle. */
    static Map<Long, byte[]> canonical(DwgDocument doc) {
        Map<String, Long> applications = new HashMap<>();
        for (DwgAppId app : doc.objects(DwgAppId.class)) {
            applications.put(app.name(), app.handle());
        }
        Charset cs = DwgStringDecoder.charsetForDwgCodePage(doc.codePage());
        ObjectWriteContext context = new ObjectWriteContext(applications, doc.codePage(), cs);
        context.setLinks(EntityChains.toLinks(doc.objectMap().values()));
        ObjectEncoder encoder = new ObjectEncoder(doc.classRegistry());
        Map<Long, byte[]> out = new HashMap<>();
        for (DwgObject o : doc.objectMap().values()) {
            try {
                out.put(o.handle(), encoder.writes(o) ? encoder.encode(o, DwgVersion.R2000, null, context) : new byte[0]);
            } catch (Exception e) {
                out.put(o.handle(), ("failed " + e).getBytes());
            }
        }
        return out;
    }
}
