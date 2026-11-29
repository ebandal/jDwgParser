package io.dwg.tools;

import java.io.File;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import io.dwg.api.DwgDocument;
import io.dwg.api.DwgReader;
import io.dwg.format.r2007.R2007FileLayout;

/**
 * Checks R2007 files with {@link R2007Check} and writes their container again ({@link R2007FileLayout}): unchanged it must be the
 * same bytes; with every section of encoding 4 and the unencrypted ones of encoding 1 written
 * anew (pages, maps, file header) it must
 * pass {@link R2007Check}, give back every section and read as the same drawing.
 *
 * <pre>java io.dwg.tools.R2007ContainerRoundTrip [file or folder ...]</pre>
 */
public final class R2007ContainerRoundTrip {

    public int files;
    public int same;
    public int rewritten;
    public final List<String> problems = new ArrayList<>();

    /** The sections written from the model, all of encoding 4. */
    public static final String[] MODEL_SECTIONS = {
        "AcDb:Header", "AcDb:Classes", "AcDb:AcDbObjects", "AcDb:Handles", "AcDb:AuxHeader",
        "AcDb:ObjFreeSpace", "AcDb:Template", "AcDb:RevHistory",
    };

    /** The sections of encoding 1 that are not encrypted (FileDepList is, with 2). */
    public static final String[] ENCODING_1_SECTIONS = {
        "AcDb:Preview", "AcDb:SummaryInfo", "AcDb:AppInfo", "AcDb:AppInfoHistory",
    };

    public static void main(String[] args) throws Exception {
        List<File> files = new ArrayList<>();
        for (String a : args) {
            ObjectRoundTrip.collect(new File(a), files);
        }
        R2007ContainerRoundTrip run = new R2007ContainerRoundTrip();
        for (File f : files) {
            run.check(f);
        }
        System.out.println(run.files + " R2007 files, " + run.same + " the same unchanged, " + run.rewritten
                + " fine written anew");
        run.problems.forEach(p -> System.out.println("   " + p));
    }

    public void check(File f) throws Exception {
        byte[] b = Files.readAllBytes(f.toPath());
        if (b.length < 6 || !new String(b, 0, 6, "US-ASCII").equals("AC1021")) {
            return;
        }
        files++;
        String name = f.getName();
        for (String p : R2007Check.check(b)) {
            problems.add(name + " as read: " + p);       // the checks hold for the files themselves
        }
        R2007FileLayout l = R2007FileLayout.read(b);
        if (Arrays.equals(b, l.write(new LinkedHashMap<>()))) {
            same++;
        } else {
            problems.add(name + ": unchanged, other bytes");
        }
        Map<String, byte[]> data = new LinkedHashMap<>();
        for (String[] names : new String[][] {MODEL_SECTIONS, ENCODING_1_SECTIONS}) {
            for (String s : names) {
                if (l.sectionData(s) != null) {
                    data.put(s, l.sectionData(s));
                }
            }
        }
        byte[] w;
        try {
            w = l.write(data, true);
        } catch (Exception e) {
            problems.add(name + ": " + e);
            return;
        }
        int before = problems.size();
        for (String p : R2007Check.check(w)) {
            problems.add(name + ": " + p);
        }
        R2007FileLayout back = R2007FileLayout.read(w);
        for (String s : l.sectionNames()) {
            if (!Arrays.equals(l.sectionData(s), back.sectionData(s))) {
                problems.add(name + ": section " + s + " differs");
            }
        }
        DwgDocument x = DwgReader.defaultReader().open(b);
        DwgDocument y = DwgReader.defaultReader().open(w);
        if (x.objectMap().size() != y.objectMap().size() || y.issues().size() > x.issues().size()) {
            problems.add(name + ": objects " + x.objectMap().size() + " -> " + y.objectMap().size() + ", issues "
                    + x.issues().size() + " -> " + y.issues().size());
        }
        if (problems.size() == before) {
            rewritten++;
        }
    }
}
