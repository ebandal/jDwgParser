package io.dwg;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.File;

import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

import io.dwg.api.DwgDocument;
import io.dwg.api.DwgReader;
import io.dwg.api.ReadIssue;
import io.dwg.entities.DwgObject;
import io.dwg.entities.concrete.DwgBlockHeader;
import io.dwg.entities.concrete.DwgSortEntsTable;

/** SORTENTSTABLE (spec §20.4.93) is read to its end, and its handles are a block and its entities. */
class SortEntsTableTest {

    @Test
    void tablesNameABlockAndItsEntities() throws Exception {
        int files = 0;
        for (String name : new String[] {"2000/TS1.dwg", "2004/HatchG.dwg", "2007/ATMOS-DC22S.dwg", "2010/gh209_1.dwg",
                "2013/gh44-error.dwg", "2018/Dynblocks.dwg"}) {
            File f = new File(Samples.path(name));
            if (!f.isFile()) {
                continue;
            }
            files++;
            DwgDocument d = DwgReader.defaultReader().open(f.toPath());
            int tables = 0;
            for (DwgObject o : d.objectMap().values()) {
                if (!(o instanceof DwgSortEntsTable)) {
                    continue;
                }
                tables++;
                DwgSortEntsTable t = (DwgSortEntsTable) o;
                assertEquals("SORTENTSTABLE", t.className());
                assertTrue(d.objectMap().get(t.block()) instanceof DwgBlockHeader, name);
                assertEquals(t.sortHandleCount(), t.size());
                for (int i = 0; i < t.size(); i++) {
                    DwgObject e = d.objectMap().get(t.entity(i));
                    assertTrue(e == null || e.isEntity(), name);        // an erased entity can stay in the table
                }
                for (ReadIssue issue : d.issues()) {
                    assertTrue(issue.handle() != t.handle(), name + " " + issue);
                }
            }
            assertTrue(tables > 0, name);
        }
        Assumptions.assumeTrue(files > 0, "no samples");
    }
}
