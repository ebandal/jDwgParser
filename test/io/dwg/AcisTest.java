package io.dwg;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.nio.file.Paths;
import java.util.List;
import java.util.UUID;
import java.util.stream.Collectors;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import io.dwg.api.DwgDocument;
import io.dwg.api.DwgReader;
import io.dwg.entities.AbstractDwgAcisEntity;

/** The ACIS models of REGION and 3DSOLID are kept as SAT text or SAB bytes. */
class AcisTest {

    /** The REGIONs and the 3DSOLID of example_*.dwg. */
    private static final long[] EXAMPLE_HANDLES = {0x176, 0x2E1, 0x37D};

    @BeforeAll
    static void samplesArePresent() {
        Samples.assumePresent();
    }

    @Test
    void r2000SolidHoldsSatText() throws Exception {
        List<AbstractDwgAcisEntity> solids = acis("2000/Cone.dwg");
        assertEquals(1, solids.size());
        String sat = solids.get(0).satText();
        assertNotNull(sat);
        assertTrue(sat.startsWith("400 "), sat.substring(0, 20));
        assertTrue(sat.contains("Autodesk AutoCAD"));
        assertEquals(4, solids.get(0).wires().size());
    }

    /**
     * A 3DSOLID is drawn by the edges of its model and the wires stored with it. The cone stores
     * its 4 generator lines (ISOLINES 4) but not its base circle, which comes from the model: a
     * circle of radius 5 round (10, 10, 0) after the body's transform.
     */
    @Test
    void solidIsDrawnByItsEdgesAndStoredWires() throws Exception {
        DwgDocument doc = DwgReader.defaultReader().open(Paths.get(Samples.path("2000/Cone.dwg")));
        io.dwg.render.model.Drawing drawing = io.dwg.render.DocumentDrawing.from(doc);
        List<io.dwg.render.model.entity.Wireframe> frames = drawing.modelSpace.stream()
                .filter(e -> e instanceof io.dwg.render.model.entity.Wireframe)
                .map(e -> (io.dwg.render.model.entity.Wireframe) e)
                .collect(Collectors.toList());
        assertEquals(1, frames.size());
        AbstractDwgAcisEntity cone = doc.objects(AbstractDwgAcisEntity.class).get(0);
        List<double[][]> wires = frames.get(0).wires;
        assertEquals(cone.wires().size() + 1, wires.size(), "4 stored wires and the base circle");
        assertEquals(cone.wires().get(0).points().get(0).x(), wires.get(0)[0][0]);
        double[][] circle = wires.get(wires.size() - 1);
        assertTrue(circle.length > 8, "the circle is drawn in segments");
        for (double[] p : circle) {
            assertEquals(5.0, Math.hypot(p[0] - 10, p[1] - 10), 1e-9);
            assertEquals(0.0, p[2], 1e-9);
        }
        assertNotNull(new io.dwg.render.Renderer().render(drawing), "the cone is drawn");
    }

    /**
     * Saved again without a record of how they were coded, the R2000 solids and regions of the
     * samples come out as stored: the unknown bit after the ACIS empty bit is 1 before R2004.
     */
    @Test
    void r2000ModelsAreWrittenAgainAsStored() throws Exception {
        for (String file : new String[] {"2000/Cone.dwg", "2000/TS1.dwg"}) {
            byte[] source = java.nio.file.Files.readAllBytes(new java.io.File(Samples.DIR, file).toPath());
            DwgDocument original = DwgReader.defaultReader().open(source);
            byte[] ours = new io.dwg.api.DwgFileWriter(io.dwg.core.version.DwgVersion.R2000).write(original);
            DwgDocument written = DwgReader.defaultReader().open(ours);
            int n = 0;
            for (AbstractDwgAcisEntity e : original.objects(AbstractDwgAcisEntity.class)) {
                byte[] x = io.dwg.tools.ObjectRoundTrip.original(source, (int) (long) original.handleRegistry().offsetFor(e.handle()).get(), false);
                byte[] y = io.dwg.tools.ObjectRoundTrip.original(ours, (int) (long) written.handleRegistry().offsetFor(e.handle()).get(), false);
                assertTrue(java.util.Arrays.equals(x, y), file + " " + Long.toHexString(e.handle()));
                n++;
            }
            assertTrue(n > 0, file);
        }
    }

    /**
     * The binary (SAB) models of ATMOS-DC22S (R2007) are not converted to SAT text: written into
     * R2000 its 58 solids are left out and reported, and the drawing has no binary model.
     */
    @Test
    void binaryModelsAreLeftOutBeforeR2004() throws Exception {
        DwgDocument source = open("2007/ATMOS-DC22S.dwg");
        io.dwg.api.DwgFileWriter writer = new io.dwg.api.DwgFileWriter(io.dwg.core.version.DwgVersion.R2000);
        DwgDocument written = DwgReader.defaultReader().open(writer.write(source));
        long reported = writer.leftOut().stream().filter(s -> s.contains("(SAB) ACIS model")).count();
        assertEquals(58, reported);
        assertEquals(0, written.objects(AbstractDwgAcisEntity.class).size());
    }

    /**
     * The models of example_2018 are in the data storage, of another form than in the entities of
     * its R2010 copy: written into R2010 and before, its 3 ACIS entities are left out and
     * reported, and none is written without its model.
     */
    @Test
    void dataStorageModelsAreLeftOutBeforeR2013() throws Exception {
        DwgDocument source = open("example_2018.dwg");
        for (io.dwg.core.version.DwgVersion v : new io.dwg.core.version.DwgVersion[] {
                io.dwg.core.version.DwgVersion.R2000, io.dwg.core.version.DwgVersion.R2007, io.dwg.core.version.DwgVersion.R2010}) {
            io.dwg.api.DwgFileWriter writer = new io.dwg.api.DwgFileWriter(v);
            DwgDocument written = DwgReader.defaultReader().open(writer.write(source));
            assertEquals(3, writer.leftOut().stream().filter(s -> s.contains("ACIS model of the data storage")).count(), v.name());
            assertEquals(0, written.objects(AbstractDwgAcisEntity.class).size(), v.name());
        }
    }

    /**
     * The data storage that holds the models from R2013 is not written: written into R2013 and
     * R2018, the 3 ACIS entities of example_2004 (models in the entities) are left out and
     * reported instead of keeping their model in the entity, which no R2013+ sample does.
     */
    @Test
    void modelsInTheEntityAreLeftOutFromR2013() throws Exception {
        DwgDocument source = open("example_2004.dwg");
        for (io.dwg.core.version.DwgVersion v : new io.dwg.core.version.DwgVersion[] {
                io.dwg.core.version.DwgVersion.R2013, io.dwg.core.version.DwgVersion.R2018}) {
            io.dwg.api.DwgFileWriter writer = new io.dwg.api.DwgFileWriter(v);
            DwgDocument written = DwgReader.defaultReader().open(writer.write(source));
            assertEquals(3, writer.leftOut().stream().filter(s -> s.contains("not written into the data storage")).count(), v.name());
            assertEquals(0, written.objects(AbstractDwgAcisEntity.class).size(), v.name());
        }
    }

    /**
     * Saved without a record into R2013 or R2018, example_2018 keeps its data storage section and
     * so the models of its 3 ACIS entities.
     */
    @Test
    void dataStorageIsCarriedBetweenR2013AndR2018() throws Exception {
        DwgDocument source = open("example_2018.dwg");
        for (io.dwg.core.version.DwgVersion v : new io.dwg.core.version.DwgVersion[] {
                io.dwg.core.version.DwgVersion.R2013, io.dwg.core.version.DwgVersion.R2018}) {
            DwgDocument written = DwgReader.defaultReader().open(new io.dwg.api.DwgFileWriter(v).write(source));
            List<AbstractDwgAcisEntity> models = written.objects(AbstractDwgAcisEntity.class);
            assertEquals(3, models.size(), v.name());
            for (AbstractDwgAcisEntity e : models) {
                AbstractDwgAcisEntity was = source.objectByHandle(e.handle(), AbstractDwgAcisEntity.class).get();
                assertTrue(java.util.Arrays.equals(was.sabData(), e.sabData()), v + " " + Long.toHexString(e.handle()));
            }
        }
    }

    @Test
    void r2004RegionHoldsSabBytes() throws Exception {
        for (AbstractDwgAcisEntity e : acis("example_2004.dwg")) {
            byte[] sab = e.sabData();
            assertNotNull(sab);
            String text = new String(sab, StandardCharsets.ISO_8859_1);
            assertTrue(text.startsWith("ACIS BinaryFile"));
            assertTrue(text.endsWith("End\u000E\u0002of\u000E\u0004ACIS\r\u0004data"));
        }
    }

    /** R13 lacks one count after the isolines; its SAT text is that of the R14 copy. */
    @Test
    void r13AndR14HoldSatText() throws Exception {
        for (String file : new String[] {"example_r13.dwg", "example_r14.dwg"}) {
            DwgDocument doc = open(file);
            for (long h : EXAMPLE_HANDLES) {
                AbstractDwgAcisEntity e = (AbstractDwgAcisEntity) doc.objectMap().get(h);
                assertNotNull(e.satText(), file + " " + Long.toHexString(h));
                assertTrue(e.satText().contains("body"), file + " " + Long.toHexString(h));
                assertEquals(4, e.isolineCount(), file);
            }
        }
    }

    /** From R2013 the model is in the data storage section, under the entity's handle. */
    @Test
    void r2013ModelComesFromTheDataStorage() throws Exception {
        for (String file : new String[] {"example_2013.dwg", "example_2018.dwg"}) {
            DwgDocument doc = open(file);
            for (long h : EXAMPLE_HANDLES) {
                AbstractDwgAcisEntity e = (AbstractDwgAcisEntity) doc.objectMap().get(h);
                assertTrue(e.isEmpty(), file);
                assertNotNull(e.sabData(), file + " " + Long.toHexString(h));
                String head = new String(e.sabData(), 0, 16, StandardCharsets.ISO_8859_1);
                assertTrue(head.contains("BinaryFile"), file + " " + head);
                assertNotNull(e.guid(), file);
                assertEquals(4, e.isolineCount(), file);
            }
            assertEquals(new UUID(0, 0), ((AbstractDwgAcisEntity) doc.objectMap().get(0x176L)).guid());
        }
    }

    private static DwgDocument open(String file) throws Exception {
        return DwgReader.defaultReader().open(Paths.get(Samples.path(file)));
    }

    private static List<AbstractDwgAcisEntity> acis(String file) throws Exception {
        DwgDocument doc = open(file);
        return doc.objectMap().values().stream().filter(o -> o instanceof AbstractDwgAcisEntity)
                .map(o -> (AbstractDwgAcisEntity) o).collect(Collectors.toList());
    }
}
