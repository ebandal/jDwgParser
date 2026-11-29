package io.dwg.tools;

import java.io.File;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import io.dwg.format.r2004.R2004FileLayout;

/**
 * Reads the container of R2004-family files and writes it again: unchanged (the file must come
 * out byte for byte), and with every section's pages compressed anew (the file must read back
 * to the same sections).
 *
 * <pre>java io.dwg.tools.R2004ContainerRoundTrip [file or folder ...]</pre>
 */
public final class R2004ContainerRoundTrip {

    public static void main(String[] args) throws Exception {
        List<File> files = new ArrayList<>();
        for (String a : args) {
            ObjectRoundTrip.collect(new File(a), files);
        }
        int same = 0;
        int all = 0;
        for (File f : files) {
            byte[] b = Files.readAllBytes(f.toPath());
            String id = b.length < 6 ? "" : new String(b, 0, 6, "US-ASCII");
            if (!id.equals("AC1018") && !id.equals("AC1024") && !id.equals("AC1027") && !id.equals("AC1032")) {
                continue;
            }
            all++;
            String result;
            try {
                R2004FileLayout l = R2004FileLayout.read(b);
                byte[] w = l.write(new HashMap<>());
                result = java.util.Arrays.equals(b, w) ? "same" : "DIFFER " + ObjectRoundTrip.difference(b, w);
                if (java.util.Arrays.equals(b, w)) {
                    same++;
                }
                // every section changed: one byte flipped and back is not a change, so give
                // copies with the last byte of data set, then compare what is read back
                Map<String, byte[]> changed = new HashMap<>();
                for (String name : l.sectionNames()) {
                    byte[] d = l.sectionData(name);
                    if (d != null && d.length > 0) {
                        d = d.clone();
                        d[d.length - 1] ^= 0x5A;
                        changed.put(name, d);
                    }
                }
                byte[] w2 = l.write(changed);
                R2004FileLayout back = R2004FileLayout.read(w2);
                int ok = 0;
                for (String name : l.sectionNames()) {
                    if (java.util.Arrays.equals(back.sectionData(name), changed.containsKey(name) ? changed.get(name) : l.sectionData(name))) {
                        ok++;
                    }
                }
                result += "; changed: " + ok + "/" + l.sectionNames().size() + " sections read back, " + w2.length + " bytes";
                io.dwg.api.DwgDocument doc = io.dwg.api.DwgReader.defaultReader().open(l.write(new HashMap<>()));
                result += "; reads: " + doc.objectMap().size() + " objects";
            } catch (Exception e) {
                result = "FAILED " + e;
                e.printStackTrace();
            }
            System.out.println(f + " " + id + ": " + result);
        }
        System.out.println(same + " of " + all + " byte for byte");
    }
}
