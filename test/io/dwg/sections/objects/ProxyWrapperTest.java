package io.dwg.sections.objects;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.File;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

import io.dwg.api.DwgDocument;
import io.dwg.api.DwgFileWriter;
import io.dwg.api.DwgReader;
import io.dwg.core.io.BitStreamReader;
import io.dwg.core.io.ByteBufferBitInput;
import io.dwg.core.version.DwgVersion;
import io.dwg.entities.AbstractDwgObject;
import io.dwg.entities.DwgObject;
import io.dwg.tools.ObjectRoundTrip;

/**
 * Objects written as proxies ({@link ProxyWrapper}): for every sample saved as R2000, R2007 and
 * R2018, each object wrapped is an ACAD_PROXY_OBJECT (an entity: ACAD_PROXY_ENTITY) with its
 * class number, the drawing format of the version it was read from, its owner (an entity: its
 * layer and proxy graphics), and its data bits, string stream and own handles as they were.
 */
class ProxyWrapperTest {

    private static final List<String> VERSIONS = Arrays.asList("AC1012", "AC1014", "AC1015", "AC1018", "AC1021", "AC1024", "AC1027", "AC1032");

    @Test
    void proxiesHoldTheObjects() throws Exception {
        String dir = System.getProperty("dwg.samples");
        File samples = new File(dir == null || dir.isEmpty() ? "samples" : dir);
        Assumptions.assumeTrue(samples.isDirectory(), "no samples");
        List<File> files = new ArrayList<>();
        ObjectRoundTrip.collect(samples, files);
        int checked = 0;
        int entities = 0;
        for (File f : files) {
            byte[] b = Files.readAllBytes(f.toPath());
            if (b.length < 6 || !VERSIONS.contains(new String(b, 0, 6, "US-ASCII"))) {
                continue;
            }
            DwgDocument doc = DwgReader.defaultReader().open(b);
            for (DwgVersion target : new DwgVersion[] {DwgVersion.R2000, DwgVersion.R2007, DwgVersion.R2018}) {
                if (doc.version() == target) {
                    continue;
                }
                DwgFileWriter writer = new DwgFileWriter(target).wrapAsProxies(true);
                DwgDocument again = DwgReader.defaultReader().open(writer.write(doc));
                for (DwgObject o : doc.objectMap().values()) {
                    if (!ProxyWrapper.wraps(o, doc.version(), target)) {
                        continue;
                    }
                    String name = f.getName() + " as " + target + ": " + Long.toHexString(o.handle());
                    DwgObject p = again.objectMap().get(o.handle());
                    if (p == null) {
                        // left out with an owner that is left out
                        assertTrue(writer.leftOut().stream().anyMatch(l -> l.contains(" " + Long.toHexString(o.handle()) + ": owned by")), name);
                        continue;
                    }
                    checked++;
                    if (o instanceof io.dwg.entities.concrete.DwgGenericEntity) {
                        checkEntity((io.dwg.entities.concrete.DwgGenericEntity) o, doc, p, target, name);
                        entities++;
                        continue;
                    }
                    assertEquals(ProxyWrapper.PROXY_OBJECT, p.rawTypeCode(), name);
                    byte[] src = ((AbstractDwgObject) o).rawData();
                    byte[] out = ((AbstractDwgObject) p).rawData();
                    ProxyWrapper.Parts sp = ProxyWrapper.parse(src, doc.version(), ((AbstractDwgObject) o).rawHandleStreamBits(), o.handle());
                    ProxyWrapper.Parts pp = ProxyWrapper.parse(out, target, ((AbstractDwgObject) p).rawHandleStreamBits(), p.handle());
                    BitStreamReader r = new BitStreamReader(new ByteBufferBitInput(out), target);
                    r.seek(pp.dataFrom);
                    assertEquals(o.rawTypeCode(), r.readBitLong(), name);
                    int version = r.readBitLong();
                    int maintenance = target.from(DwgVersion.R2018) ? r.readBitLong() : version >>> 16;
                    assertEquals(ProxyWrapper.versionNumber(doc.version()), version & 0xFFFF, name);
                    assertEquals(doc.maintenanceVersion(), maintenance, name);
                    assertEquals(false, r.getInput().readBit(), name);
                    assertTrue(sameBits(src, sp.dataFrom, sp.dataTo, out, r.position(), pp.dataTo), name + " data");
                    assertTrue(sameBits(src, sp.handlesFrom, sp.handlesTo, out, pp.handlesFrom, pp.handlesTo), name + " handles");
                    if (sp.stringsFrom >= 0) {
                        assertTrue(sameBits(src, sp.stringsFrom, sp.stringsTo, out, pp.stringsFrom, pp.stringsTo), name + " strings");
                    }
                    assertEquals(o.ownerHandle().rawHandle(), p.ownerHandle().rawHandle(), name);
                }
            }
        }
        assertTrue(checked > 1000, "only " + checked + " proxies");
        assertTrue(entities > 50, "only " + entities + " proxy entities");
    }

    /** An entity written as an ACAD_PROXY_ENTITY, read back. */
    private static void checkEntity(io.dwg.entities.concrete.DwgGenericEntity o, DwgDocument doc, DwgObject written,
                                    DwgVersion target, String name) {
        assertEquals(ProxyWrapper.PROXY_ENTITY, written.rawTypeCode(), name);
        io.dwg.entities.concrete.DwgProxyEntity p = (io.dwg.entities.concrete.DwgProxyEntity) written;
        assertEquals(o.rawTypeCode(), p.classId(), name);
        assertEquals(ProxyWrapper.versionNumber(doc.version()), p.version(), name);
        assertEquals(doc.maintenanceVersion(), p.maintenanceVersion(), name);
        assertEquals(false, p.isDxfFormat(), name);
        byte[] src = o.rawData();
        ProxyWrapper.Parts sp = ProxyWrapper.parts(o, doc.version());
        assertTrue(sameBits(src, sp.dataFrom, sp.dataTo, p.data(), 0, p.dataBits()), name + " data");
        if (sp.stringsFrom >= 0) {
            assertTrue(sameBits(src, sp.stringsFrom, sp.stringsTo, p.strings(), 0, p.stringBits()), name + " strings");
        }
        // the entity's own handles, as values
        BitStreamReader r = new BitStreamReader(new ByteBufferBitInput(src), doc.version());
        r.seek(sp.handlesFrom);
        List<Long> handles = new ArrayList<>();
        while (r.position() < sp.handlesTo) {
            handles.add(r.readHandleReference(o.handle()));
        }
        List<Long> back = new ArrayList<>();
        p.objectHandles().forEach(h -> back.add(h.rawHandle()));
        assertEquals(handles, back, name + " handles");
        assertEquals(o.layerHandle().rawHandle(), p.layerHandle().rawHandle(), name + " layer");
        // the graphics as they were, their texts in the form of the version written (chapter 29)
        assertTrue(Arrays.equals(ProxyGraphics.forVersion(o.graphicData(), doc.version(), target,
                io.dwg.core.util.DwgStringDecoder.charsetForDwgCodePage(doc.codePage())), p.graphicData()), name + " graphics");
        assertEquals(o.entityMode(), p.entityMode(), name + " entity mode");
    }

    private static boolean sameBits(byte[] a, long af, long at, byte[] b, long bf, long bt) {
        if (at - af != bt - bf) {
            return false;
        }
        for (long i = 0; i < at - af; i++) {
            if (bit(a, af + i) != bit(b, bf + i)) {
                return false;
            }
        }
        return true;
    }

    private static boolean bit(byte[] b, long at) {
        return ((b[(int) (at >>> 3)] >>> (7 - (at & 7))) & 1) != 0;
    }
}
