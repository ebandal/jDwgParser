package io.dwg.sections.objects;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.io.File;

import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

import io.dwg.api.DwgDocument;
import io.dwg.api.DwgFileWriter;
import io.dwg.api.DwgReader;
import io.dwg.core.io.BitStreamReader;
import io.dwg.core.io.ByteBufferBitInput;
import io.dwg.core.type.DwgHandleRef;
import io.dwg.core.version.DwgVersion;
import io.dwg.entities.concrete.DwgLine;

/** The AcDbColor of an entity color (spec §2.11, flag 0x4000): its handle is in the handle stream. */
class ColorHandleTest {

    /** The common data of a HATCH in an R2007 drawing: the linetype scale follows the color number. */
    @Test
    void noHandleFollowsTheColorNumber() throws Exception {
        String bits = "0" + "10" + "10" + "1"               // no graphic, model space, no reactors, no dictionary
                + "00" + "01010101" + "11000000"            // the color number C055
                + "01" + "00" + "00" + "00" + "00000000"    // linetype scale 1, flags
                + "10" + "00011101";                        // visible, lineweight 29
        byte[] data = new byte[bits.length() / 8 + 9];
        for (int i = 0; i < bits.length(); i++) {
            data[i / 8] |= (bits.charAt(i) - '0') << (7 - i % 8);
        }
        BitStreamReader r = new BitStreamReader(new ByteBufferBitInput(data), DwgVersion.R2007);
        EntityHeaderReader.readCommonEntityData(r, DwgVersion.R2007);
        assertEquals(bits.length(), r.getInput().position());
        ObjectHeaderData header = ObjectHeaderData.of(r);
        assertEquals(0x55, header.colorIndex);
        assertEquals(1.0, header.linetypeScale, 0);
        assertEquals(29, header.lineWeight);
    }

    @Test
    void theHandleIsWrittenAndReadBack() throws Exception {
        String dir = System.getProperty("dwg.samples");
        if (dir == null || dir.isEmpty()) {
            dir = System.getenv("DWG_SAMPLES");
        }
        File sample = new File(dir == null || dir.isEmpty() ? "samples" : dir, "example_2004.dwg");
        Assumptions.assumeTrue(sample.isFile(), "sample drawings not found");
        for (DwgVersion v : new DwgVersion[] {DwgVersion.R2004, DwgVersion.R2007, DwgVersion.R2010, DwgVersion.R2018}) {
            DwgDocument doc = DwgReader.defaultReader().open(sample.toPath());
            DwgLine line = doc.objects(DwgLine.class).get(0);
            long color = line.layerHandle().rawHandle();    // any object that is there
            line.setColorHandle(DwgHandleRef.of(color));
            DwgDocument again = DwgReader.defaultReader().open(new DwgFileWriter(v).write(doc));
            DwgLine read = (DwgLine) again.objectMap().get(line.handle());
            assertEquals(color, read.colorHandle().rawHandle(), v.toString());
            assertEquals(line.start(), read.start(), v.toString());
            assertEquals(line.end(), read.end(), v.toString());
            assertEquals(color, read.layerHandle().rawHandle(), v.toString());
        }
    }
}
