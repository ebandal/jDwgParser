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
import io.dwg.core.version.DwgVersion;
import io.dwg.entities.EmbeddedMText;
import io.dwg.entities.concrete.DwgAttdef;
import io.dwg.entities.concrete.DwgAttrib;

/**
 * Multi-line R2018 attributes (spec §20.4.4, attribute type 2 or 4 with an embedded MTEXT), from
 * a drawing AutoCAD made (samples/autocad-made/multiline_2018.dwg: a block with a multi-line
 * ATTDEF, inserted with a two-line value). Saved as R2018 without a record, the attributes read
 * back with the same embedded MTEXT and the same handle references after the style; saved as
 * R2013 they are single-line attributes and the loss is reported.
 */
class MultiLineAttributeTest {

    private static final String FILE = "autocad-made/multiline_2018.dwg";

    @Test
    void autoCadsMultiLineAttributesAreRead() throws Exception {
        DwgDocument doc = open();
        DwgAttrib attrib = doc.objects(DwgAttrib.class).get(0);
        DwgAttdef attdef = doc.objects(DwgAttdef.class).get(0);
        assertEquals(2, attrib.multiLine().attributeType());
        assertEquals("Value one\\PValue two", attrib.multiLine().text());
        assertEquals(4, attdef.multiLine().attributeType());
        assertEquals("First line\\PSecond line", attdef.multiLine().text());
        for (EmbeddedMText m : new EmbeddedMText[] {attrib.multiLine(), attdef.multiLine()}) {
            // the embedded MTEXT's owner (0), layer, linetype, a fourth handle and style, and the
            // registered application (0): six references after the attribute's style
            long[] h = m.handles();
            assertEquals(12, h.length);
            assertEquals(4, h[0]);
            assertEquals(0, h[1]);
            assertEquals(0, h[11]);
        }
        assertTrue(doc.issues().stream().noneMatch(i -> i.toString().contains("handles left unread")), doc.issues().toString());
    }

    @Test
    void aMultiLineAttributeIsWrittenAndReadBack() throws Exception {
        DwgDocument doc = open();
        DwgAttrib attrib = doc.objects(DwgAttrib.class).get(0);
        EmbeddedMText m = attrib.multiLine();

        byte[] written = new DwgFileWriter(DwgVersion.R2018).write(doc);
        DwgDocument again = DwgReader.defaultReader().open(written);
        DwgAttrib read = (DwgAttrib) again.objectMap().get(attrib.handle());
        assertNotNull(read.multiLine());
        assertEquals(2, read.multiLine().attributeType());
        assertEquals(m.text(), read.multiLine().text());
        assertEquals(m.beforeBits(), read.multiLine().beforeBits());
        assertArrayEquals(m.before(), read.multiLine().before());
        assertEquals(m.afterBits(), read.multiLine().afterBits());
        assertArrayEquals(m.after(), read.multiLine().after());
        assertArrayEquals(m.handles(), read.multiLine().handles());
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

    private static DwgDocument open() throws Exception {
        Samples.assumePresent();
        File f = new File(Samples.DIR, FILE);
        org.junit.jupiter.api.Assumptions.assumeTrue(f.isFile(), f + " not found");
        return DwgReader.defaultReader().open(Files.readAllBytes(f.toPath()));
    }
}
