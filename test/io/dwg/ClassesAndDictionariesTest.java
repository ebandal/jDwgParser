package io.dwg;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import io.dwg.api.DwgDocument;
import io.dwg.api.DwgReader;
import io.dwg.api.ReadIssue;
import io.dwg.core.type.DwgHandleRef;
import io.dwg.entities.DwgObject;
import io.dwg.entities.XDataRecord;
import io.dwg.entities.concrete.DwgDictionary;
import io.dwg.entities.concrete.DwgXrecord;
import io.dwg.sections.classes.DwgClassDefinition;

/** Classes, dictionaries and XRECORDs of the same drawing in every version. */
class ClassesAndDictionariesTest {

    private static final String[] FILES = {
        "example_r14.dwg", "example_2000.dwg", "example_2004.dwg", "example_2007.dwg",
        "example_2010.dwg", "example_2013.dwg", "example_2018.dwg",
    };

    @BeforeAll
    static void samplesArePresent() {
        Samples.assumePresent();
    }

    @Test
    void classesAreNumberedInOrderAndKnowEntitiesFromObjects() throws Exception {
        for (String file : FILES) {
            List<ReadIssue> issues = new ArrayList<>();
            DwgDocument doc = DwgReader.defaultReader().onIssue(issues::add).open(Paths.get(Samples.path(file)));
            List<DwgClassDefinition> classes = doc.customClasses();
            assertFalse(classes.isEmpty(), file);
            for (int i = 0; i < classes.size(); i++) {
                assertEquals(500 + i, classes.get(i).classNumber(), file);
            }
            assertEquals(Boolean.FALSE, entityFlag(classes, "DICTIONARYVAR"), file);
            assertEquals(Boolean.TRUE, entityFlag(classes, "ACAD_TABLE"), file);
            assertTrue(issues.stream().noneMatch(i -> i.kind() == ReadIssue.Kind.SECTION), file + " " + issues);
            assertEquals(issues, doc.issues(), file);
        }
    }

    /** The IMAGEDEF of the same drawing in every version (spec §20.4.81), read to its end. */
    @Test
    void imageDefinitionsHaveTheirFile() throws Exception {
        for (String version : new String[] {"2000", "2004", "2007", "2010", "2013"}) {
            String file = version + "/Leader.dwg";
            int found = 0;
            for (DwgObject o : DwgReader.defaultReader().open(Paths.get(Samples.path(file))).objectMap().values()) {
                if (o instanceof io.dwg.entities.concrete.DwgGenericObject
                        && "IMAGEDEF".equals(((io.dwg.entities.concrete.DwgGenericObject) o).className())) {
                    io.dwg.entities.concrete.DwgGenericObject d = (io.dwg.entities.concrete.DwgGenericObject) o;
                    found++;
                    assertEquals("/Users/rurban/Pictures/your name.jpeg", d.value("FILEPATH"), file);
                    assertEquals(io.dwg.core.type.Point3D.of(300, 168, 0), d.value("SIZE"), file);
                    assertEquals(Boolean.TRUE, d.value("ISLOADED"), file);
                    assertEquals(0, ((Number) d.value("RESUNITS")).intValue(), file);
                    assertEquals(1 / 300.0, ((io.dwg.core.type.Point3D) d.value("PIXELSIZE")).x(), 1e-3, file);
                }
            }
            assertEquals(1, found, file);
        }
    }

    /** The clip boundary of a block reference (spec §20.4.94), read to its end. */
    @Test
    void spatialFilterHasItsBoundary() throws Exception {
        List<ReadIssue> issues = new ArrayList<>();
        DwgDocument doc = DwgReader.defaultReader().onIssue(issues::add).open(Paths.get(Samples.path("2013/gh44-error.dwg")));
        io.dwg.entities.concrete.DwgGenericObject f = (io.dwg.entities.concrete.DwgGenericObject) doc.objectMap().get(0xbb75L);
        assertEquals("SPATIAL_FILTER", f.className());
        assertEquals(6, ((List<?>) f.value("CLIPBOUNDARY")).size());
        assertEquals(1, ((Number) f.value("DISPLAYBOUNDARY")).intValue());
        io.dwg.entities.concrete.DwgInsert clipped = (io.dwg.entities.concrete.DwgInsert) doc.objectMap().get(0xba93L);
        double[] m = (double[]) f.value("INVERSEBLOCKTRANSFORM");
        assertEquals(-clipped.insertionPoint().x(), m[3], 1e-6);
        assertEquals(1.0, m[0], 1e-12);
        assertEquals(1.0, ((double[]) f.value("CLIPTRANSFORM"))[10], 1e-12);
        assertTrue(issues.stream().noneMatch(i -> i.handle() == 0xbb75L), issues.toString());
    }

    @Test
    void namedObjectDictionaryAndXrecordsAreRead() throws Exception {
        for (String file : FILES) {
            DwgDocument doc = DwgReader.defaultReader().open(Paths.get(Samples.path(file)));
            Map<Long, DwgObject> objects = doc.objectMap();
            // the named object dictionary is owned by no one and holds ACAD_GROUP
            DwgDictionary root = objects.values().stream()
                    .filter(o -> o instanceof DwgDictionary && ((DwgDictionary) o).getEntry("ACAD_GROUP") != null)
                    .map(o -> (DwgDictionary) o).findFirst().orElse(null);
            assertNotNull(root, file);
            for (DwgHandleRef entry : root.entries().values()) {
                assertTrue(objects.containsKey(entry.rawHandle()), file + " entry " + entry);
            }
            int xrecords = 0;
            for (DwgObject o : objects.values()) {
                if (o instanceof DwgXrecord) {
                    xrecords++;
                    for (XDataRecord item : ((DwgXrecord) o).items()) {
                        assertTrue(item.groupCode() >= 0, file + " XRECORD " + Long.toHexString(o.handle()) + " not read to its end");
                    }
                }
            }
            assertTrue(xrecords > 0, file);
        }
    }

    private static Boolean entityFlag(List<DwgClassDefinition> classes, String dxfName) {
        return classes.stream().filter(c -> dxfName.equals(c.dxfRecordName())).map(DwgClassDefinition::isEntity)
                .findFirst().orElse(null);
    }
}
