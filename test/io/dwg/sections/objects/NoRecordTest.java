package io.dwg.sections.objects;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.File;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

import io.dwg.api.DwgDocument;
import io.dwg.api.DwgReader;
import io.dwg.core.util.DwgStringDecoder;
import io.dwg.core.version.DwgVersion;
import io.dwg.entities.DwgObject;
import io.dwg.entities.concrete.DwgAppId;
import io.dwg.sections.handles.HandleEntry;
import io.dwg.tools.ObjectRoundTrip;

/**
 * Objects written without their record (as into another version) in the version they were read
 * from have the bytes of the file: all objects of the R2004 to R2018 samples (decisions 28,
 * 35-41, 47 and 48 of the design: padding, handle codes, texts, EED, MTEXT defaults, attribute
 * lock positions, the VIEWPORT clip boundary code ...).
 */
class NoRecordTest {

    @Test
    void objectsWrittenWithoutARecordHaveTheBytesOfTheFile() throws Exception {
        String dir = System.getProperty("dwg.samples");
        File samples = new File(dir == null || dir.isEmpty() ? "samples" : dir);
        Assumptions.assumeTrue(samples.isDirectory(), "no samples");
        for (String version : new String[] {"2004", "2007", "2010", "2013", "2018"}) {
            List<String> differ = new ArrayList<>();
            int same = differ(new File(samples, version), differ);
            assertTrue(same > 3000, version + ": only " + same + " objects");
            assertEquals(0, differ.size(), version + ": " + differ.subList(0, Math.min(5, differ.size())));
        }
    }

    /** The objects of the files in {@code folder} written without a record: the number identical, the others into {@code differ}. */
    private static int differ(File folder, List<String> differ) throws Exception {
        int same = 0;
        File[] files = folder.listFiles();
        for (File f : files == null ? new File[0] : files) {
            if (!f.getName().toLowerCase().endsWith(".dwg")) {
                continue;
            }
            byte[] bytes = Files.readAllBytes(f.toPath());
            DwgDocument doc = DwgReader.defaultReader().open(bytes);
            DwgVersion v = doc.version();
            byte[] section = v.from(DwgVersion.R2004) ? ObjectRoundTrip.objectsSection(bytes, v) : bytes;
            Map<String, Long> applications = new HashMap<>();
            for (DwgAppId app : doc.objects(DwgAppId.class)) {
                applications.put(app.name(), app.handle());
            }
            ObjectWriteContext c = new ObjectWriteContext(applications, doc.codePage(),
                    DwgStringDecoder.charsetForDwgCodePage(doc.codePage()));
            c.setObjects(doc.objectMap());
            c.setTargetMaintenance(doc.maintenanceVersion());
            c.setLinks(EntityChains.toLinks(doc.objectMap().values()));
            ObjectEncoder encoder = new ObjectEncoder(doc.classRegistry());
            for (HandleEntry e : doc.handleRegistry().sortedEntries()) {
                DwgObject o = doc.objectMap().get(e.handle());
                if (o == null || !encoder.writes(o)) {
                    continue;
                }
                byte[] written = encoder.encode(o, v, null, c);
                byte[] original = ObjectRoundTrip.original(section, (int) e.offset(), v.from(DwgVersion.R2010));
                if (java.util.Arrays.equals(original, written)) {
                    same++;
                } else {
                    differ.add(f.getName() + " " + Long.toHexString(o.handle()) + " " + o.objectType());
                }
            }
        }
        return same;
    }
}
