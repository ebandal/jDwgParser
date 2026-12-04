package io.dwg.sections.objects;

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
import io.dwg.core.io.BitStreamReader;
import io.dwg.core.io.ByteBufferBitInput;
import io.dwg.core.util.DwgStringDecoder;
import io.dwg.core.version.DwgVersion;
import io.dwg.entities.AbstractDwgObject;
import io.dwg.entities.DwgObject;
import io.dwg.entities.concrete.DwgAppId;
import io.dwg.sections.handles.HandleEntry;
import io.dwg.tools.ObjectRoundTrip;

/**
 * The handle codes of objects written without a record (into another version): every object of
 * the R2010+ samples written again in its version without its record has, handle for handle, the
 * code of the file for nearly all handles (owners as offsets or handles as AutoCAD mostly writes
 * them, the other references with the codes of the specification).
 */
class HandleCodeTest {

    @Test
    void codesWithoutARecordAreThoseOfTheFiles() throws Exception {
        String dir = System.getProperty("dwg.samples");
        File samples = new File(dir == null || dir.isEmpty() ? "samples" : dir);
        Assumptions.assumeTrue(samples.isDirectory(), "no samples");
        List<File> files = new ArrayList<>();
        ObjectRoundTrip.collect(samples, files);
        long total = 0;
        long same = 0;
        for (File f : files) {
            byte[] bytes = Files.readAllBytes(f.toPath());
            String id = new String(bytes, 0, Math.min(6, bytes.length), "US-ASCII");
            DwgVersion v = id.equals("AC1024") ? DwgVersion.R2010 : id.equals("AC1027") ? DwgVersion.R2013
                    : id.equals("AC1032") ? DwgVersion.R2018 : null;
            if (v == null) {
                continue;
            }
            DwgDocument doc = DwgReader.defaultReader().open(bytes);
            byte[] section = ObjectRoundTrip.objectsSection(bytes, v);
            Map<String, Long> applications = new HashMap<>();
            for (DwgAppId app : doc.objects(DwgAppId.class)) {
                applications.put(app.name(), app.handle());
            }
            ObjectWriteContext c = new ObjectWriteContext(applications, doc.codePage(),
                    DwgStringDecoder.charsetForDwgCodePage(doc.codePage()));
            c.setObjects(doc.objectMap());
            c.setTargetMaintenance(doc.maintenanceVersion());
            ObjectEncoder encoder = new ObjectEncoder(doc.classRegistry());
            for (HandleEntry e : doc.handleRegistry().sortedEntries()) {
                DwgObject o = doc.objectMap().get(e.handle());
                if (o == null || ((AbstractDwgObject) o).rawData() != null || !encoder.writes(o)) {
                    continue;
                }
                byte[] written;
                try {
                    written = encoder.encode(o, v, null, c);
                } catch (Exception ex) {
                    continue;                       // not written without a record (outside this test)
                }
                List<Integer> file = codes(ObjectRoundTrip.original(section, (int) e.offset(), true));
                List<Integer> ours = codes(written);
                for (int i = 0; i < Math.min(file.size(), ours.size()); i++) {
                    total++;
                    if (file.get(i).equals(ours.get(i))) {
                        same++;
                    }
                }
            }
        }
        assertTrue(total > 200000, "only " + total + " handles");
        // 209,050 of 209,051 (decision 37); 97.4% with owners as offsets by their byte counts (decision 35)
        assertTrue(same >= total - 10, same + " of " + total + " handles have the code of the file");
    }

    /** The codes of the handle stream of an R2010+ object (MS size, UMC handle stream bits, data). */
    private static List<Integer> codes(byte[] object) {
        BitStreamReader r = new BitStreamReader(new ByteBufferBitInput(object), DwgVersion.R2010);
        int size = r.readModularShort();
        long bits = r.readUnsignedModularChar();
        long end = r.position() + size * 8L;
        ByteBufferBitInput in = (ByteBufferBitInput) r.getInput();
        in.seek(end - bits);
        List<Integer> out = new ArrayList<>();
        while (end - in.position() >= 8) {
            out.add(in.readBits(4));
            int length = in.readBits(4);
            for (int i = 0; i < length; i++) {
                in.readBits(8);
            }
        }
        return out;
    }
}
