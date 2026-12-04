package io.dwg;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.File;
import java.nio.file.Files;

import org.junit.jupiter.api.Test;

import io.dwg.api.DwgDocument;
import io.dwg.api.DwgFileWriter;
import io.dwg.api.DwgReader;
import io.dwg.core.version.DwgVersion;
import io.dwg.entities.DwgObject;
import io.dwg.entities.DwgObjectType;
import io.dwg.entities.concrete.DwgCellStyle;
import io.dwg.sections.objects.readers.TableStyles;

/**
 * An R2010+ table style saved before R2010 gets the cell style map AutoCAD's older copies have
 * (decision 45): the R2010 Arc.dwg as R2007 (its style has an empty extension dictionary) and the
 * R2018 one as R2000 (its style has none, so one is made) have the cell styles of AutoCAD's map.
 */
class CellStyleMapTest {

    @Test
    void olderVersionsGetTheCellStyleMap() throws Exception {
        Samples.assumePresent();
        assertMap("2010", "2007", DwgVersion.R2007, 1);
        assertMap("2018", "2000", DwgVersion.R2000, 2);
    }

    private static void assertMap(String from, String to, DwgVersion v, int created) throws Exception {
        DwgFileWriter writer = new DwgFileWriter(v);
        byte[] written = writer.write(DwgReader.defaultReader().open(
                Files.readAllBytes(new File(Samples.DIR, from + "/Arc.dwg").toPath())));
        DwgDocument ours = DwgReader.defaultReader().open(written);
        DwgDocument autocad = DwgReader.defaultReader().open(Files.readAllBytes(new File(Samples.DIR, to + "/Arc.dwg").toPath()));
        DwgCellStyle map = map(ours);
        assertNotNull(map, from + " -> " + to);
        assertEquals(String.valueOf(map(autocad).value("CELLSTYLES")), String.valueOf(map.value("CELLSTYLES")), from + " -> " + to);
        assertTrue(writer.created().stream().filter(s -> !s.startsWith("VP_ENT_HDR_CONTROL")).count() == created,
                writer.created().toString());
    }

    private static DwgCellStyle map(DwgDocument doc) {
        for (DwgObject o : doc.objectMap().values()) {
            if (o.objectType() == DwgObjectType.ACAD_TABLESTYLE) {
                return TableStyles.mapObject(o, doc.objectMap()::get);
            }
        }
        return null;
    }
}
