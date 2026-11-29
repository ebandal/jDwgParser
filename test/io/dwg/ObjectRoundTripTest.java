package io.dwg;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import io.dwg.tools.ObjectRoundTrip;

/**
 * Every object of the R13–R2018 samples comes out byte for byte as it is in the file when written
 * again (doc/records/design-version-neutral-model.md, stages 2–5). All types of the samples are
 * written: a new type in a sample, without a writer, fails too. The one gap left: the R2010+
 * table (TABLECONTENT), which fails with that message.
 */
class ObjectRoundTripTest {

    @Test
    void writtenObjectsAreTheSameBytes() throws Exception {
        Samples.assumePresent();
        List<File> files = new ArrayList<>();
        collect(Samples.DIR, files);
        ObjectRoundTrip run = new ObjectRoundTrip();
        run.only = null;                           // R13–R2018, each in its own version
        for (File f : files) {
            run.check(f);
        }
        assertTrue(run.files > 0, "no R13–R2018 samples");
        int same = 0;
        StringBuilder wrong = new StringBuilder();
        for (Map.Entry<String, ObjectRoundTrip.Tally> e : run.byType.entrySet()) {
            ObjectRoundTrip.Tally t = e.getValue();
            same += t.same;
            if (e.getKey().equals("ACAD_TABLE") && t.differ == 0 && t.unsupported == 0
                    && t.failed == t.examples.stream().filter(x -> x.contains("the R2010+ table is not written yet")).count()) {
                continue;                          // the known gap
            }
            if (t.differ + t.failed + t.unsupported > 0) {
                wrong.append(e.getKey()).append(": ").append(t.differ).append(" differ, ")
                        .append(t.failed).append(" failed, ").append(t.unsupported).append(" not written; ");
            }
        }
        assertEquals("", wrong.toString());
        assertTrue(same > 1000, "only " + same + " objects written");
    }

    private static void collect(File f, List<File> out) {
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
}
