package io.dwg;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.File;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import io.dwg.api.DwgDocument;
import io.dwg.api.DwgReader;
import io.dwg.api.R2000FileWriter;
import io.dwg.core.type.Point3D;
import io.dwg.entities.concrete.DwgLine;
import io.dwg.tools.FileRoundTrip;
import io.dwg.tools.ObjectRoundTrip;

/**
 * R2000 files written again from the model (doc/records/design-version-neutral-model.md, stage 2):
 * byte for byte the same when nothing changed, and a changed drawing reads back with the change.
 */
class R2000FileWriterTest {

    @Test
    void unchangedFilesAreTheSameBytes() throws Exception {
        Samples.assumePresent();
        List<File> files = new ArrayList<>();
        ObjectRoundTrip.collect(Samples.DIR, files);
        FileRoundTrip run = new FileRoundTrip();
        for (File f : files) {
            run.check(f);
        }
        assertTrue(run.files > 0, "no R2000 samples");
        StringBuilder wrong = new StringBuilder();
        for (Map.Entry<String, FileRoundTrip.Tally> e : run.byPart.entrySet()) {
            FileRoundTrip.Tally t = e.getValue();
            if (t.differ + t.failed > 0) {
                wrong.append(e.getKey()).append(": ").append(t.differ).append(" differ, ")
                        .append(t.failed).append(" failed; ");
            }
            assertEquals(run.files, t.same + t.differ + t.failed, e.getKey());
        }
        assertEquals("", wrong.toString());
    }

    /** Read without layout and encodings: written with the standard layout, the same drawing comes back. */
    @Test
    void withoutTheLayoutTheSameDrawingComesBack() throws Exception {
        Samples.assumePresent();
        List<File> files = new ArrayList<>();
        ObjectRoundTrip.collect(Samples.DIR, files);
        io.dwg.tools.StandardLayoutRoundTrip run = new io.dwg.tools.StandardLayoutRoundTrip();
        for (File f : files) {
            run.check(f);
        }
        assertTrue(run.files > 0, "no R2000 samples");
        assertEquals(List.of(), run.problems);
        assertEquals(run.files, run.same);
    }

    @Test
    void aChangedDrawingReadsBack() throws Exception {
        File f = new File(Samples.DIR, "2000/Line.dwg");
        org.junit.jupiter.api.Assumptions.assumeTrue(f.isFile(), "no " + f);
        DwgDocument doc = DwgReader.defaultReader().keepEncodings(true).open(Files.readAllBytes(f.toPath()));
        DwgLine line = doc.objects(DwgLine.class).get(0);
        line.setStart(Point3D.of(123.456, -7.25, 0));
        doc.header().set("LTSCALE", 2.5);
        long saves = doc.saveCount();
        doc.setSaveCount(saves + 1);
        doc.header().set("TDUPDATE_MS", 12345);
        R2000FileWriter writer = new R2000FileWriter();
        byte[] written = writer.write(doc);
        assertEquals(List.of(), writer.leftOut());

        DwgDocument again = DwgReader.defaultReader().keepEncodings(true).open(written);
        assertEquals(List.of(), again.issues());
        assertEquals(doc.objectMap().size(), again.objectMap().size());
        DwgLine back = (DwgLine) again.objectMap().get(line.handle());
        assertEquals(123.456, back.start().x());
        assertEquals(-7.25, back.start().y());
        assertEquals(2.5, again.header().get("LTSCALE"));
        assertEquals(saves + 1, again.saveCount());
        io.dwg.sections.appdata.AuxHeader aux = io.dwg.sections.appdata.AuxHeader.read(again.fileLayout().auxHeader());
        assertEquals(12345, aux.get("TDUPDATE_MS"));
        assertEquals(saves + 1, aux.get("SAVES_AGAIN"));
        assertArrayEquals(written, new R2000FileWriter().write(again));
    }
}
