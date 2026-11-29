package io.dwg.sections.objects;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.File;
import java.nio.file.Files;

import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

import io.dwg.api.DwgDocument;
import io.dwg.api.DwgReader;
import io.dwg.entities.AbstractDwgObject;
import io.dwg.entities.DwgObject;

/**
 * Objects kept as bytes, put into the frame of the other version ({@link ObjectEncoder#reframe}):
 * for the drawings of the samples saved both as R2000 and as R2004, each object the encoder
 * re-frames comes out as the other file has it, each way.
 */
class ReframeTest {

    @Test
    void reframedObjectsAreThoseOfTheOtherFile() throws Exception {
        String dir = System.getProperty("dwg.samples");
        File samples = new File(dir == null || dir.isEmpty() ? "samples" : dir);
        File r2000 = new File(samples, "2000");
        File r2004 = new File(samples, "2004");
        Assumptions.assumeTrue(r2000.isDirectory() && r2004.isDirectory(), "no samples");
        int checked = 0;
        File[] names = r2000.listFiles();
        for (File a : names == null ? new File[0] : names) {
            File b = new File(r2004, a.getName());
            if (!b.isFile()) {
                continue;
            }
            DwgDocument x = DwgReader.defaultReader().open(Files.readAllBytes(a.toPath()));
            DwgDocument y = DwgReader.defaultReader().open(Files.readAllBytes(b.toPath()));
            for (DwgDocument[] pair : new DwgDocument[][] {{x, y}, {y, x}}) {
                for (DwgObject o : pair[0].objectMap().values()) {
                    byte[] raw = ((AbstractDwgObject) o).rawData();
                    DwgObject other = pair[1].objectMap().get(o.handle());
                    if (raw == null || other == null || ((AbstractDwgObject) other).rawData() == null
                            || !ObjectEncoder.reframes(o, pair[0].version(), pair[1].version())) {
                        continue;
                    }
                    checked++;
                    assertArrayEquals(((AbstractDwgObject) other).rawData(),
                            ObjectEncoder.reframe(raw, pair[0].version(), pair[1].version(), o.handle(), null),
                            a.getName() + " " + Long.toHexString(o.handle()) + " " + pair[0].version() + " -> " + pair[1].version());
                }
            }
        }
        assertTrue(checked > 0, "no objects re-framed");
    }
}
