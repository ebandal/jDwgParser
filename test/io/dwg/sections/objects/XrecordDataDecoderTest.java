package io.dwg.sections.objects;

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.File;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

import io.dwg.api.DwgDocument;
import io.dwg.api.DwgReader;
import io.dwg.core.util.DwgStringDecoder;
import io.dwg.core.version.DwgVersion;
import io.dwg.entities.concrete.DwgXrecord;
import io.dwg.tools.ObjectRoundTrip;

/**
 * {@link XrecordDataDecoder#encode} is the counterpart of {@link XrecordDataDecoder#decode}: the
 * items of every XRECORD of the R14–R2018 samples encode to its data bytes again, so an XRECORD
 * can be written into a version whose strings are encoded otherwise.
 */
class XrecordDataDecoderTest {

    @Test
    void itemsEncodeToTheDataBytes() throws Exception {
        String dir = System.getProperty("dwg.samples");
        File samples = new File(dir == null || dir.isEmpty() ? "samples" : dir);
        Assumptions.assumeTrue(samples.isDirectory(), "no samples");
        List<File> files = new ArrayList<>();
        ObjectRoundTrip.collect(samples, files);
        int checked = 0;
        for (File f : files) {
            DwgDocument d;
            try {
                d = DwgReader.defaultReader().open(Files.readAllBytes(f.toPath()));
            } catch (Exception e) {
                continue;                           // versions this library does not read
            }
            if (!d.version().from(DwgVersion.R14)) {
                continue;
            }
            for (DwgXrecord x : d.objects(DwgXrecord.class)) {
                // the one drawing of code page 29 has 30 in its strings (see encode)
                byte[] b = XrecordDataDecoder.encode(x.items(), d.version(),
                        DwgStringDecoder.charsetForDwgCodePage(d.codePage()), d.codePage() == 29 ? 30 : d.codePage());
                assertTrue(Arrays.equals(x.recordData(), b), f.getName() + " " + Long.toHexString(x.handle()));
                checked++;
            }
        }
        assertTrue(checked > 4000, "only " + checked + " XRECORDs");
    }
}
