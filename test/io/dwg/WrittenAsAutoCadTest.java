package io.dwg;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

import java.io.File;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.util.Arrays;

import org.junit.jupiter.api.Test;

import io.dwg.api.DwgFileWriter;
import io.dwg.api.DwgReader;
import io.dwg.core.util.R2004Lz77Compressor;
import io.dwg.core.util.R2004Lz77Decompressor;
import io.dwg.core.version.DwgVersion;

/**
 * Parts of a file written without the records of a read file, in the form AutoCAD gives them:
 * compressed pages end with 0x11 0 0; the header's handles have the codes of spec §9 (HANDSEED
 * 0, the control objects and the named object dictionary 3); the bits after the last class are
 * ones; an R2018 file has an AuxHeader of 129 bytes.
 */
class WrittenAsAutoCadTest {

    @Test
    void compressedPagesEndWith0x11AndTwoZeros() {
        byte[] data = new byte[0x7400];
        for (int i = 0; i < data.length; i++) {
            data[i] = (byte) (i % 97 < 40 ? i : 0);
        }
        byte[] c = R2004Lz77Compressor.compress(data);
        assertArrayEquals(new byte[] {0x11, 0, 0}, Arrays.copyOfRange(c, c.length - 3, c.length));
        assertArrayEquals(data, new R2004Lz77Decompressor().decompress(c, data.length));
    }

    @Test
    void anR2000FileWrittenWithoutRecordsHasTheHeaderAndClassesOfAutoCad() throws Exception {
        Samples.assumePresent();
        byte[] source = Files.readAllBytes(new File(Samples.DIR, "2000/Arc.dwg").toPath());
        byte[] written = new DwgFileWriter(DwgVersion.R2000).write(DwgReader.defaultReader().open(source));
        for (int locator = 0; locator < 2; locator++) {          // header variables, classes
            assertArrayEquals(section(source, locator), section(written, locator), "locator " + locator);
        }
    }

    @Test
    void anR2018FileWrittenWithoutRecordsHasAnAuxHeader() throws Exception {
        Samples.assumePresent();
        byte[] source = Files.readAllBytes(new File(Samples.DIR, "2018/Arc.dwg").toPath());
        byte[] written = new DwgFileWriter(DwgVersion.R2018).write(DwgReader.defaultReader().open(source));
        byte[] aux = DwgReader.defaultReader().keepEncodings(true).open(written).container().sectionData("AcDb:AuxHeader");
        assertNotNull(aux);
        assertEquals(129, aux.length);
    }

    /** The bytes of an R2000 file's section at {@code locator} (spec §3.2). */
    private static byte[] section(byte[] file, int locator) {
        ByteBuffer b = ByteBuffer.wrap(file).order(ByteOrder.LITTLE_ENDIAN);
        int at = b.getInt(0x19 + 9 * locator + 1);
        int size = b.getInt(0x19 + 9 * locator + 5);
        return Arrays.copyOfRange(file, at, at + size);
    }

    /**
     * An R2018 file of maintenance version 0 (as AutoCAD saves them now) written again in R2018
     * without a record keeps that maintenance version, in the file header at 0x0B and 0x12, and
     * every object is as AutoCAD wrote it (their padding depends on the maintenance version).
     */
    @Test
    void anR2018FileKeepsItsMaintenanceVersion() throws Exception {
        Samples.assumePresent();
        File f = new File(Samples.DIR, "autocad-made/multiline_2018.dwg");
        org.junit.jupiter.api.Assumptions.assumeTrue(f.isFile());
        byte[] source = Files.readAllBytes(f.toPath());
        io.dwg.api.DwgDocument doc = DwgReader.defaultReader().open(source);
        byte[] ours = new DwgFileWriter(DwgVersion.R2018).write(doc);
        assertEquals(0, ours[0x0B]);
        assertEquals(0, ours[0x12]);
        io.dwg.api.DwgDocument again = DwgReader.defaultReader().open(ours);
        byte[] os = io.dwg.tools.ObjectRoundTrip.objectsSection(ours, DwgVersion.R2018);
        byte[] ts = io.dwg.tools.ObjectRoundTrip.objectsSection(source, DwgVersion.R2018);
        int same = 0;
        for (long h : doc.objectMap().keySet()) {
            byte[] x = io.dwg.tools.ObjectRoundTrip.original(os, (int) (long) again.handleRegistry().offsetFor(h).get(), true);
            byte[] y = io.dwg.tools.ObjectRoundTrip.original(ts, (int) (long) doc.handleRegistry().offsetFor(h).get(), true);
            if (Arrays.equals(x, y)) {
                same++;
            }
        }
        assertEquals(doc.objectMap().size(), same);
    }

    /**
     * AutoCAD's copies with a VERTEX_2D of equal widths (the short form of §20.4.12), an
     * OLE2FRAME (its byte after the data) and an R2018 3DSOLID with a GUID (the bit before it),
     * written again in their version without a record, have all their objects as AutoCAD wrote
     * them. The copies (dwg/autocad-saveas) are not in git; without them the test is skipped.
     */
    @Test
    void autoCadCopiesAreWrittenAgainAsTheyWere() throws Exception {
        File copies = new File(System.getProperty("dwg.autocadCopies", "dwg/autocad-saveas"));
        org.junit.jupiter.api.Assumptions.assumeTrue(copies.isDirectory(), "no AutoCAD copies");
        for (String name : new String[] {"2004/2000_PolyLine2D.dwg", "2018/2000_PolyLine2D.dwg", "2004/2000_TS1.dwg",
                "2018/2000_TS1.dwg", "2018/2000_Cone.dwg", "2013/2000_Cone.dwg"}) {
            DwgVersion v = DwgVersion.valueOf("R" + name.substring(0, 4));
            byte[] source = Files.readAllBytes(new File(copies, name).toPath());
            io.dwg.api.DwgDocument doc = DwgReader.defaultReader().open(source);
            byte[] ours = new DwgFileWriter(v).write(doc);
            io.dwg.api.DwgDocument again = DwgReader.defaultReader().open(ours);
            byte[] os = io.dwg.tools.ObjectRoundTrip.objectsSection(ours, v);
            byte[] ts = io.dwg.tools.ObjectRoundTrip.objectsSection(source, v);
            for (long h : doc.objectMap().keySet()) {
                byte[] x = io.dwg.tools.ObjectRoundTrip.original(os, (int) (long) again.handleRegistry().offsetFor(h).get(), v.from(DwgVersion.R2010));
                byte[] y = io.dwg.tools.ObjectRoundTrip.original(ts, (int) (long) doc.handleRegistry().offsetFor(h).get(), v.from(DwgVersion.R2010));
                assertArrayEquals(y, x, name + " " + Long.toHexString(h));
            }
        }
    }
}
