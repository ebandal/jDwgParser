package io.dwg;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.File;
import java.nio.file.Files;

import org.junit.jupiter.api.Test;

import io.dwg.api.DwgDocument;
import io.dwg.api.DwgFileWriter;
import io.dwg.api.DwgReader;
import io.dwg.core.io.BitWriter;
import io.dwg.core.version.DwgVersion;
import io.dwg.entities.EmbeddedMText;
import io.dwg.entities.concrete.DwgAttrib;

/**
 * Multi-line R2018 attributes (spec §20.4.4, attribute type 2 with an embedded MTEXT). No sample
 * has one, so one is made: an ATTRIB of an R2018 sample gets an embedded MTEXT built field by
 * field as the specification lists them. Saved as R2018 it reads back with the same embedded
 * MTEXT and saves again to the same bytes; saved as R2013 it is a single-line attribute and the
 * loss is reported. (Not checked against a file AutoCAD wrote.)
 */
class MultiLineAttributeTest {

    @Test
    void aMultiLineAttributeIsWrittenAndReadBack() throws Exception {
        Samples.assumePresent();
        File f = new File(Samples.DIR, "example_2018.dwg");
        DwgDocument doc = DwgReader.defaultReader().open(Files.readAllBytes(f.toPath()));
        DwgAttrib attrib = doc.objects(DwgAttrib.class).get(0);
        EmbeddedMText m = embedded();
        attrib.setMultiLine(m);

        byte[] written = new DwgFileWriter(DwgVersion.R2018).write(doc);
        DwgDocument again = DwgReader.defaultReader().open(written);
        DwgAttrib read = (DwgAttrib) again.objectMap().get(attrib.handle());
        assertNotNull(read.multiLine());
        assertEquals(2, read.multiLine().attributeType());
        assertEquals("first line\\Psecond line", read.multiLine().text());
        assertEquals(m.beforeBits(), read.multiLine().beforeBits());
        assertArrayEquals(m.before(), read.multiLine().before());
        assertEquals(m.afterBits(), read.multiLine().afterBits());
        assertArrayEquals(m.after(), read.multiLine().after());
        assertEquals(attrib.tag(), read.tag());
        assertEquals(attrib.flags(), read.flags());
        assertArrayEquals(written, new DwgFileWriter(DwgVersion.R2018).write(again));

        DwgFileWriter older = new DwgFileWriter(DwgVersion.R2013);
        DwgDocument r2013 = DwgReader.defaultReader().open(older.write(doc));
        DwgAttrib single = (DwgAttrib) r2013.objectMap().get(attrib.handle());
        assertNull(single.multiLine());
        assertEquals(attrib.tag(), single.tag());
        assertTrue(older.lost().stream().anyMatch(l -> l.contains("multi-line attribute")), older.lost().toString());
    }

    /** An embedded MTEXT (§20.4.4 / §20.4.46 from the entity mode on), without annotative data. */
    private static EmbeddedMText embedded() {
        BitWriter before = new BitWriter(DwgVersion.R2018);
        before.writeBits(0, 2);                  // entity mode
        before.writeBitLong(0);                  // reactors
        before.writeBit(true);                   // no extension dictionary
        before.writeBit(false);                  // no DS data
        before.writeBitShort(256);               // color by layer
        before.writeBitDouble(1.0);              // linetype scale
        before.writeBits(0, 2);                  // linetype flags
        before.writeBits(0, 2);                  // plot style flags
        before.writeBits(0, 2);                  // material flags
        before.writeRawChar(0);                  // shadow flags
        before.writeBits(0, 3);                  // visual style flags
        before.writeBitShort(0);                 // invisibility
        before.writeRawChar(29);                 // lineweight
        before.write3BitDouble(1, 2, 0);         // insertion point
        before.write3BitDouble(0, 0, 1);         // extrusion
        before.write3BitDouble(1, 0, 0);         // x-axis direction
        before.writeBitDouble(10);               // rectangle width
        before.writeBitDouble(0);                // rectangle height
        before.writeBitDouble(2.5);              // text height
        before.writeBitShort(1);                 // attachment
        before.writeBitShort(5);                 // drawing direction
        before.writeBitDouble(5);                // extents height
        before.writeBitDouble(9);                // extents width
        BitWriter after = new BitWriter(DwgVersion.R2018);
        after.writeBitShort(1);                  // line spacing style
        after.writeBitDouble(1.0);               // line spacing factor
        after.writeBit(false);                   // unknown
        after.writeBitLong(0);                   // background flags
        after.writeBit(false);                   // annotative: no second copy of the fields
        after.writeBitShort(0);                  // annotative data size
        return new EmbeddedMText(2, before.toByteArray(), before.position(), "first line\\Psecond line",
                after.toByteArray(), after.position(), false, null);
    }
}
