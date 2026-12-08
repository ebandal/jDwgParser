package io.dwg;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.File;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import io.dwg.api.DwgDocument;
import io.dwg.api.DwgReader;
import io.dwg.api.DwgFileWriter;
import io.dwg.core.type.Point3D;
import io.dwg.entities.concrete.DwgLine;
import io.dwg.tools.FileRoundTrip;
import io.dwg.tools.ObjectRoundTrip;

/**
 * R2000 files written again from the model (doc/records/design-version-neutral-model.md, stage 2):
 * byte for byte the same when nothing changed, and a changed drawing reads back with the change.
 */
class DwgFileWriterTest {

    @Test
    void unchangedFilesAreTheSameBytes() throws Exception {
        Samples.assumePresent();
        List<File> files = new ArrayList<>();
        ObjectRoundTrip.collect(Samples.DIR, files);
        FileRoundTrip run = new FileRoundTrip();
        run.only = null;                           // R13, R14 and R2000 files, each in its own version
        for (File f : files) {
            run.check(f);
        }
        assertTrue(run.files > 0, "no R2000 samples");
        StringBuilder wrong = new StringBuilder();
        for (Map.Entry<String, FileRoundTrip.Tally> e : run.byPart.entrySet()) {
            FileRoundTrip.Tally t = e.getValue();
            if (t.differ + t.failed > 0) {
                wrong.append(e.getKey()).append(": ").append(t.differ).append(" differ, ")
                        .append(t.failed).append(" failed; ");
            }
            assertEquals(run.files, t.same + t.differ + t.failed, e.getKey());
        }
        assertEquals("", wrong.toString());
    }

    /** R2004 files (stage 4): the whole file written from the model in the file's container. */
    @Test
    void unchangedR2004FilesAreTheSameBytes() throws Exception {
        Samples.assumePresent();
        List<File> files = new ArrayList<>();
        ObjectRoundTrip.collect(Samples.DIR, files);
        FileRoundTrip run = new FileRoundTrip();
        run.only = io.dwg.core.version.DwgVersion.R2004;
        for (File f : files) {
            run.check(f);
        }
        assertTrue(run.files > 0, "no R2004 samples");
        FileRoundTrip.Tally t = run.byPart.get("whole file");
        assertEquals(run.files, t.same, "differ " + t.differ + ", failed " + t.failed);
    }

    /** R2007, R2010, R2013 and R2018 files written again from the model, with their containers, are the same bytes. */
    @Test
    void unchangedR2007ToR2018FilesAreTheSameBytes() throws Exception {
        Samples.assumePresent();
        List<File> files = new ArrayList<>();
        ObjectRoundTrip.collect(Samples.DIR, files);
        int checked = 0;
        for (io.dwg.core.version.DwgVersion v : new io.dwg.core.version.DwgVersion[] {
                io.dwg.core.version.DwgVersion.R2007, io.dwg.core.version.DwgVersion.R2010, io.dwg.core.version.DwgVersion.R2013,
                io.dwg.core.version.DwgVersion.R2018}) {
            FileRoundTrip run = new FileRoundTrip();
            run.only = v;
            for (File f : files) {
                run.check(f);
            }
            checked += run.files;
            FileRoundTrip.Tally t = run.byPart.get("whole file");
            if (run.files > 0) {
                assertEquals(run.files, t.same, v + ": differ " + t.differ + ", failed " + t.failed);
            }
        }
        assertTrue(checked > 0, "no R2007–R2018 samples");
    }

    /**
     * The container of every R2004–R2018 sample (spec chapter 4) written again: unchanged it is
     * the same bytes; with every section changed the sections read back as written.
     */
    @Test
    void r2004ContainersComeBack() throws Exception {
        Samples.assumePresent();
        List<File> files = new ArrayList<>();
        ObjectRoundTrip.collect(Samples.DIR, files);
        int checked = 0;
        for (File f : files) {
            byte[] b = Files.readAllBytes(f.toPath());
            String id = new String(b, 0, 6, "US-ASCII");
            if (!id.equals("AC1018") && !id.equals("AC1024") && !id.equals("AC1027") && !id.equals("AC1032")) {
                continue;
            }
            checked++;
            io.dwg.format.r2004.R2004FileLayout l = io.dwg.format.r2004.R2004FileLayout.read(b);
            assertArrayEquals(b, l.write(new java.util.HashMap<>()), f.toString());
            Map<String, byte[]> changed = new java.util.HashMap<>();
            for (String name : l.sectionNames()) {
                byte[] d = l.sectionData(name).clone();
                if (d.length > 0) {
                    d[d.length - 1] ^= 0x5A;
                }
                changed.put(name, d);
            }
            io.dwg.format.r2004.R2004FileLayout back = io.dwg.format.r2004.R2004FileLayout.read(l.write(changed));
            for (String name : l.sectionNames()) {
                assertArrayEquals(changed.get(name), back.sectionData(name), f + " " + name);
            }
        }
        assertTrue(checked > 0, "no R2004+ samples");
    }

    /** Read without layout and encodings: written with the standard layout, the same drawing comes back. */
    @Test
    void withoutTheLayoutTheSameDrawingComesBack() throws Exception {
        Samples.assumePresent();
        List<File> files = new ArrayList<>();
        ObjectRoundTrip.collect(Samples.DIR, files);
        io.dwg.tools.StandardLayoutRoundTrip run = new io.dwg.tools.StandardLayoutRoundTrip();
        for (File f : files) {
            run.check(f);
        }
        assertTrue(run.files > 0, "no R2000 samples");
        assertEquals(java.util.Collections.emptyList(), run.problems);
        assertEquals(run.files, run.same);
    }

    /**
     * R13/R14 drawings saved as R2000 (stage 3): they read back without new read issues, with the
     * same entities, and without references to the objects that were left out.
     */
    @Test
    void r13AndR14DrawingsSaveAsR2000() throws Exception {
        Samples.assumePresent();
        List<File> files = new ArrayList<>();
        ObjectRoundTrip.collect(Samples.DIR, files);
        int checked = 0;
        for (File f : files) {
            byte[] b = Files.readAllBytes(f.toPath());
            String id = new String(b, 0, Math.min(6, b.length), "US-ASCII");
            if (!id.equals("AC1012") && !id.equals("AC1014")) {
                continue;
            }
            checked++;
            DwgDocument doc = DwgReader.defaultReader().open(b);
            DwgFileWriter writer = new DwgFileWriter();
            DwgDocument again = DwgReader.defaultReader().open(writer.write(doc));
            String name = f.getName();
            assertTrue(again.issues().size() <= doc.issues().size(), name + ": " + again.issues());
            // the entities of classes this library does not read are left out, each named (decision 54)
            for (io.dwg.entities.DwgEntity e : doc.objects(io.dwg.entities.DwgEntity.class)) {
                String h = " " + Long.toHexString(e.handle()) + ":";
                assertTrue(again.objectMap().containsKey(e.handle()) || writer.leftOut().stream().anyMatch(l -> l.contains(h)),
                        name + h);
            }
            assertEquals(io.dwg.core.version.DwgVersion.R2000, again.version(), name);
            for (io.dwg.entities.DwgObject o : again.objectMap().values()) {
                io.dwg.entities.AbstractDwgObject ao = (io.dwg.entities.AbstractDwgObject) o;
                List<io.dwg.core.type.DwgHandleRef> refs = new ArrayList<>(ao.reactorHandles());
                ao.xDicHandle().ifPresent(refs::add);
                if (ao.ownerHandle() != null) {
                    refs.add(ao.ownerHandle());
                }
                if (o instanceof io.dwg.entities.concrete.DwgDictionary) {
                    refs.addAll(((io.dwg.entities.concrete.DwgDictionary) o).entries().values());
                }
                for (io.dwg.core.type.DwgHandleRef h : refs) {
                    // references the source already had to objects it does not have are kept as they were
                    assertTrue(h == null || h.rawHandle() == 0 || again.objectMap().containsKey(h.rawHandle())
                                    || !doc.objectMap().containsKey(h.rawHandle()),
                            name + ": " + o.objectType() + " " + Long.toHexString(o.handle())
                                    + " refers to " + Long.toHexString(h.rawHandle()));
                }
            }
        }
        assertTrue(checked > 0, "no R13/R14 samples");
    }

    /** R2000 drawings saved as R14 read back as R14, without new read issues and with the same entities. */
    @Test
    void r2000DrawingsSaveAsR14() throws Exception {
        Samples.assumePresent();
        List<File> files = new ArrayList<>();
        ObjectRoundTrip.collect(Samples.DIR, files);
        int checked = 0;
        for (File f : files) {
            byte[] b = Files.readAllBytes(f.toPath());
            if (b.length < 6 || !new String(b, 0, 6, "US-ASCII").equals("AC1015")) {
                continue;
            }
            checked++;
            DwgDocument doc = DwgReader.defaultReader().open(b);
            DwgFileWriter writer = new DwgFileWriter(io.dwg.core.version.DwgVersion.R14);
            DwgDocument again = DwgReader.defaultReader().open(writer.write(doc));
            assertEquals(io.dwg.core.version.DwgVersion.R14, again.version(), f.getName());
            assertTrue(again.issues().size() <= doc.issues().size(), f.getName() + ": " + again.issues());
            assertEquals(doc.entities().size(), again.entities().size(), f.getName());
        }
        assertTrue(checked > 0, "no R2000 samples");
    }

    /**
     * Drawings of R13–R2018 files saved in every version R13–R2018 without the layout or
     * container of a file of that version (the standard layouts; R2007 ones pass all checks of
     * {@link io.dwg.tools.R2007Check}): they read back in that version without
     * new read issues, with every object that was written (the entities left out are kept as
     * bytes of another version, or tables of R13–R2007 files for R2010+); the result written again
     * from its own container is the same file.
     */
    @Test
    void drawingsSaveWithoutAContainer() throws Exception {
        Samples.assumePresent();
        List<File> files = new ArrayList<>();
        ObjectRoundTrip.collect(Samples.DIR, files);
        java.util.List<String> versions = java.util.Arrays.asList("AC1012", "AC1014", "AC1015", "AC1018", "AC1021", "AC1024", "AC1027", "AC1032");
        int checked = 0;
        for (File f : files) {
            byte[] b = Files.readAllBytes(f.toPath());
            if (b.length < 6 || !versions.contains(new String(b, 0, 6, "US-ASCII"))) {
                continue;
            }
            DwgDocument doc = DwgReader.defaultReader().open(b);
            for (io.dwg.core.version.DwgVersion target : new io.dwg.core.version.DwgVersion[] {
                    io.dwg.core.version.DwgVersion.R13, io.dwg.core.version.DwgVersion.R14,
                    io.dwg.core.version.DwgVersion.R2000,
                    io.dwg.core.version.DwgVersion.R2004, io.dwg.core.version.DwgVersion.R2007,
                    io.dwg.core.version.DwgVersion.R2010, io.dwg.core.version.DwgVersion.R2013,
                    io.dwg.core.version.DwgVersion.R2018}) {
                checked++;
                String name = f.getName() + " as " + target;
                DwgFileWriter writer = new DwgFileWriter(target);
                byte[] written = writer.write(doc);
                if (target == io.dwg.core.version.DwgVersion.R2007) {
                    assertEquals(java.util.Collections.emptyList(), io.dwg.tools.R2007Check.check(written), name);
                }
                DwgDocument again = DwgReader.defaultReader().keepEncodings(true).open(written);
                assertEquals(target, again.version(), name);
                assertTrue(again.issues().size() <= doc.issues().size(), name + ": " + again.issues());
                assertEquals(doc.objectMap().size() - writer.leftOut().size() + writer.created().size(),
                        again.objectMap().size(), name);
                for (io.dwg.entities.DwgEntity e : doc.entities()) {
                    boolean leftOut = writer.leftOut().stream().anyMatch(l -> l.contains(" " + Long.toHexString(e.handle()) + ":"));
                    assertEquals(!leftOut, again.objectMap().get(e.handle()) instanceof io.dwg.entities.DwgEntity,
                            name + ": " + e.objectType() + " " + Long.toHexString(e.handle()));
                }
                assertArrayEquals(written, new DwgFileWriter(target).write(again), name);
            }
        }
        assertTrue(checked > 0, "no R13–R2018 samples");
    }

    /**
     * R2004 drawings saved as R2000: they read back as R2000 without new read issues, with every
     * entity that was written, and the same file when written again; what R2000 cannot hold
     * (RGB colors, transparency) is reported.
     */
    @Test
    void r2004DrawingsSaveAsR2000() throws Exception {
        Samples.assumePresent();
        List<File> files = new ArrayList<>();
        ObjectRoundTrip.collect(Samples.DIR, files);
        int checked = 0;
        boolean colorsReported = false;
        for (File f : files) {
            byte[] b = Files.readAllBytes(f.toPath());
            if (b.length < 6 || !new String(b, 0, 6, "US-ASCII").equals("AC1018")) {
                continue;
            }
            checked++;
            String name = f.getName();
            DwgDocument doc = DwgReader.defaultReader().open(b);
            DwgFileWriter writer = new DwgFileWriter();
            byte[] written = writer.write(doc);
            DwgDocument again = DwgReader.defaultReader().keepEncodings(true).open(written);
            assertEquals(io.dwg.core.version.DwgVersion.R2000, again.version(), name);
            assertTrue(again.issues().size() <= doc.issues().size(), name + ": " + again.issues());
            // with the viewport entity header table R2000 has (DwgFileWriter#created)
            assertEquals(java.util.Arrays.asList("VP_ENT_HDR_CONTROL " + Long.toHexString(((io.dwg.core.type.DwgHandleRef) doc.header().get("HANDSEED")).rawHandle())),
                    writer.created(), name);
            assertEquals(doc.objectMap().size() - writer.leftOut().size() + 1, again.objectMap().size(), name);
            int entities = 0;
            for (io.dwg.entities.DwgEntity e : doc.objects(io.dwg.entities.DwgEntity.class)) {
                if (again.objectMap().containsKey(e.handle())) {
                    entities++;             // those of classes not read are left out (decision 54)
                }
            }
            assertEquals(entities, again.objects(io.dwg.entities.DwgEntity.class).size(), name);
            assertArrayEquals(written, new DwgFileWriter().write(again), name);
            colorsReported |= writer.lost().stream().anyMatch(l -> l.startsWith("entity color RGB"));
        }
        assertTrue(checked > 0, "no R2004 samples");
        assertTrue(colorsReported, "HatchG.dwg has RGB colors");
    }

    @Test
    void aChangedDrawingReadsBack() throws Exception {
        File f = new File(Samples.DIR, "2000/Line.dwg");
        org.junit.jupiter.api.Assumptions.assumeTrue(f.isFile(), "no " + f);
        DwgDocument doc = DwgReader.defaultReader().keepEncodings(true).open(Files.readAllBytes(f.toPath()));
        DwgLine line = doc.objects(DwgLine.class).get(0);
        line.setStart(Point3D.of(123.456, -7.25, 0));
        doc.header().set("LTSCALE", 2.5);
        long saves = doc.saveCount();
        doc.setSaveCount(saves + 1);
        doc.header().set("TDUPDATE_MS", 12345);
        DwgFileWriter writer = new DwgFileWriter();
        byte[] written = writer.write(doc);
        assertEquals(java.util.Collections.emptyList(), writer.leftOut());

        DwgDocument again = DwgReader.defaultReader().keepEncodings(true).open(written);
        assertEquals(java.util.Collections.emptyList(), again.issues());
        assertEquals(doc.objectMap().size(), again.objectMap().size());
        DwgLine back = (DwgLine) again.objectMap().get(line.handle());
        assertEquals(123.456, back.start().x());
        assertEquals(-7.25, back.start().y());
        assertEquals(2.5, again.header().get("LTSCALE"));
        assertEquals(saves + 1, again.saveCount());
        io.dwg.sections.appdata.AuxHeader aux = io.dwg.sections.appdata.AuxHeader.read(again.fileLayout().auxHeader());
        assertEquals(12345, aux.get("TDUPDATE_MS"));
        assertEquals(saves + 1, aux.get("SAVES_AGAIN"));
        assertArrayEquals(written, new DwgFileWriter().write(again));
    }

    /** As {@link #aChangedDrawingReadsBack}, for an R2004 file: the changed pages are compressed anew. */
    @Test
    void aChangedR2004DrawingReadsBack() throws Exception {
        File f = new File(Samples.DIR, "2004/Line.dwg");
        org.junit.jupiter.api.Assumptions.assumeTrue(f.isFile(), "no " + f);
        DwgDocument doc = DwgReader.defaultReader().keepEncodings(true).open(Files.readAllBytes(f.toPath()));
        DwgLine line = doc.objects(DwgLine.class).get(0);
        line.setStart(Point3D.of(123.456, -7.25, 0));
        doc.header().set("LTSCALE", 2.5);
        long saves = doc.saveCount();
        doc.setSaveCount(saves + 1);
        doc.header().set("TDUPDATE_MS", 12345);
        DwgFileWriter writer = new DwgFileWriter(io.dwg.core.version.DwgVersion.R2004);
        byte[] written = writer.write(doc);
        assertEquals(java.util.Collections.emptyList(), writer.leftOut());

        DwgDocument again = DwgReader.defaultReader().keepEncodings(true).open(written);
        assertEquals(java.util.Collections.emptyList(), again.issues());
        assertEquals(doc.objectMap().size(), again.objectMap().size());
        DwgLine back = (DwgLine) again.objectMap().get(line.handle());
        assertEquals(123.456, back.start().x());
        assertEquals(-7.25, back.start().y());
        assertEquals(2.5, again.header().get("LTSCALE"));
        assertEquals(saves + 1, again.saveCount());
        io.dwg.sections.appdata.AuxHeader aux = io.dwg.sections.appdata.AuxHeader.read(
                again.containerLayout().sectionData("AcDb:AuxHeader"));
        assertEquals(12345, aux.get("TDUPDATE_MS"));
        assertEquals(saves + 1, aux.get("SAVES_AGAIN"));
        assertArrayEquals(written, new DwgFileWriter(io.dwg.core.version.DwgVersion.R2004).write(again));
    }

    /** As {@link #aChangedR2004DrawingReadsBack}, for an R2018 file (string streams, R2010+ object frame). */
    @Test
    void aChangedR2018DrawingReadsBack() throws Exception {
        File f = new File(Samples.DIR, "2018/Line.dwg");
        org.junit.jupiter.api.Assumptions.assumeTrue(f.isFile(), "no " + f);
        DwgDocument doc = DwgReader.defaultReader().keepEncodings(true).open(Files.readAllBytes(f.toPath()));
        DwgLine line = doc.objects(DwgLine.class).get(0);
        line.setStart(Point3D.of(123.456, -7.25, 0));
        doc.header().set("LTSCALE", 2.5);
        doc.header().set("TDUPDATE_MS", 12345);
        DwgFileWriter writer = new DwgFileWriter(io.dwg.core.version.DwgVersion.R2018);
        byte[] written = writer.write(doc);
        assertEquals(java.util.Collections.emptyList(), writer.leftOut());

        DwgDocument again = DwgReader.defaultReader().keepEncodings(true).open(written);
        assertEquals(java.util.Collections.emptyList(), again.issues());
        assertEquals(io.dwg.core.version.DwgVersion.R2018, again.version());
        assertEquals(doc.objectMap().size(), again.objectMap().size());
        DwgLine back = (DwgLine) again.objectMap().get(line.handle());
        assertEquals(123.456, back.start().x());
        assertEquals(-7.25, back.start().y());
        assertEquals(2.5, again.header().get("LTSCALE"));
        assertEquals((Object) 12345, again.header().get("TDUPDATE_MS"));
        assertArrayEquals(written, new DwgFileWriter(io.dwg.core.version.DwgVersion.R2018).write(again));
    }

    /**
     * The container of every R2007 sample (spec chapter 5) written again: unchanged it is the same
     * bytes; with every section of encoding 4 written anew (pages, maps, file header) it passes
     * all checks of {@link io.dwg.tools.R2007Check} and reads back as the same drawing.
     */
    @Test
    void r2007ContainersComeBack() throws Exception {
        Samples.assumePresent();
        List<File> files = new ArrayList<>();
        ObjectRoundTrip.collect(Samples.DIR, files);
        io.dwg.tools.R2007ContainerRoundTrip run = new io.dwg.tools.R2007ContainerRoundTrip();
        for (File f : files) {
            run.check(f);
        }
        assertTrue(run.files > 0, "no R2007 samples");
        assertEquals(java.util.Collections.emptyList(), run.problems);
        assertEquals(run.files, run.same);
        assertEquals(run.files, run.rewritten);
    }

    /** As {@link #aChangedR2004DrawingReadsBack}, for an R2007 file: the changed pages, the maps and the file header are written anew. */
    @Test
    void aChangedR2007DrawingReadsBack() throws Exception {
        File f = new File(Samples.DIR, "2007/Line.dwg");
        org.junit.jupiter.api.Assumptions.assumeTrue(f.isFile(), "no " + f);
        DwgDocument doc = DwgReader.defaultReader().keepEncodings(true).open(Files.readAllBytes(f.toPath()));
        DwgLine line = doc.objects(DwgLine.class).get(0);
        line.setStart(Point3D.of(123.456, -7.25, 0));
        doc.header().set("LTSCALE", 2.5);
        long saves = doc.saveCount();
        doc.setSaveCount(saves + 1);
        DwgFileWriter writer = new DwgFileWriter(io.dwg.core.version.DwgVersion.R2007);
        byte[] written = writer.write(doc);
        assertEquals(java.util.Collections.emptyList(), writer.leftOut());
        assertEquals(java.util.Collections.emptyList(), io.dwg.tools.R2007Check.check(written));

        DwgDocument again = DwgReader.defaultReader().keepEncodings(true).open(written);
        assertEquals(java.util.Collections.emptyList(), again.issues());
        assertEquals(io.dwg.core.version.DwgVersion.R2007, again.version());
        assertEquals(doc.objectMap().size(), again.objectMap().size());
        DwgLine back = (DwgLine) again.objectMap().get(line.handle());
        assertEquals(123.456, back.start().x());
        assertEquals(-7.25, back.start().y());
        assertEquals(2.5, again.header().get("LTSCALE"));
        assertEquals(saves + 1, again.saveCount());
        assertArrayEquals(written, new DwgFileWriter(io.dwg.core.version.DwgVersion.R2007).write(again));
    }

    /**
     * The header variables a version adds get, in a drawing saved from an earlier version, the
     * value AutoCAD's own copy of the same drawing in that version has (the samples have the same
     * drawings in R14, R2000 ... R2018); only values of one drawing (CAMERAHEIGHT) and the last
     * bit of a double (LOFTANG*) differ.
     */
    @Test
    void headerVariablesOfAnotherVersionAreThoseOfAutoCADsCopies() throws Exception {
        Samples.assumePresent();
        String[][] pairs = {{"r14", "2000"}, {"2000", "2004"}, {"2004", "2007"}, {"2007", "2010"}, {"2010", "2013"}, {"2000", "r14"}};
        int compared = 0;
        for (String[] p : pairs) {
            File[] fs = new File(Samples.DIR, p[0]).listFiles();
            for (File f : fs == null ? new File[0] : fs) {
                File g = new File(Samples.DIR, p[1] + "/" + f.getName());
                if (!g.isFile()) {
                    continue;
                }
                DwgDocument x = DwgReader.defaultReader().open(Files.readAllBytes(f.toPath()));
                DwgDocument y = DwgReader.defaultReader().open(Files.readAllBytes(g.toPath()));
                DwgDocument z = DwgReader.defaultReader().open(new DwgFileWriter(y.version()).write(x));
                List<String> source = io.dwg.sections.header.HeaderSectionParser.names(x.version());
                for (String n : io.dwg.sections.header.HeaderSectionParser.names(y.version())) {
                    if (source.contains(n) || n.startsWith("TD") || n.endsWith("GUID") || n.startsWith("UNKNOWN")
                            || n.equals("HANDSEED") || n.equals("CAMERAHEIGHT")
                            || y.header().get(n) instanceof io.dwg.core.type.DwgHandleRef) {
                        continue;
                    }
                    compared++;
                    Object a = y.header().get(n);
                    Object b = z.header().get(n);
                    if (a instanceof Double && b instanceof Double) {
                        assertEquals((Double) a, (Double) b, 1e-12, f.getName() + " " + p[0] + "->" + p[1] + " " + n);
                    } else {
                        assertEquals(String.valueOf(a), String.valueOf(b), f.getName() + " " + p[0] + "->" + p[1] + " " + n);
                    }
                }
            }
        }
        assertTrue(compared > 500, "only " + compared + " variables compared");
    }

    /** DIMBLK of a DIMSTYLE is a block handle from R2000 and a block name up to R14: saved as R14 and back it is the same block. */
    @Test
    void dimstyleArrowBlocksMoveBetweenNamesAndHandles() throws Exception {
        File f = new File(Samples.DIR, "2000/Line.dwg");
        org.junit.jupiter.api.Assumptions.assumeTrue(f.isFile(), "no " + f);
        DwgDocument doc = DwgReader.defaultReader().open(Files.readAllBytes(f.toPath()));
        io.dwg.entities.concrete.DwgBlockHeader block = doc.objects(io.dwg.entities.concrete.DwgBlockHeader.class).get(0);
        io.dwg.entities.concrete.DwgDimStyle style = doc.objects(io.dwg.entities.concrete.DwgDimStyle.class).get(0);
        style.set("DIMBLK", io.dwg.core.type.DwgHandleRef.of(block.handle()));
        DwgDocument r14 = DwgReader.defaultReader().open(new DwgFileWriter(io.dwg.core.version.DwgVersion.R14).write(doc));
        io.dwg.entities.concrete.DwgDimStyle s14 = (io.dwg.entities.concrete.DwgDimStyle) r14.objectMap().get(style.handle());
        assertEquals(block.name(), s14.get("DIMBLK"));
        DwgDocument back = DwgReader.defaultReader().open(new DwgFileWriter().write(r14));
        io.dwg.entities.concrete.DwgDimStyle s2000 = (io.dwg.entities.concrete.DwgDimStyle) back.objectMap().get(style.handle());
        assertEquals(block.handle(), ((io.dwg.core.type.DwgHandleRef) s2000.get("DIMBLK")).rawHandle());
        assertEquals(46, s2000.get("DIMDSEP"));                // a field R14 has not: the samples' value
    }

    /**
     * MLEADERSTYLE (§20.4.87) saved in another version is AutoCAD's copy of the same drawing in that
     * version: the fields, and the ACAD_MLEADERVER extended data that holds the style's version
     * before R2010.
     */
    @Test
    void mleaderStylesOfAnotherVersionAreThoseOfAutoCADsCopies() throws Exception {
        Samples.assumePresent();
        int compared = 0;
        for (String[] p : new String[][] {{"2018", "2000"}, {"2000", "2018"}, {"2007", "2004"}, {"2004", "2010"}}) {
            File[] fs = new File(Samples.DIR, p[0]).listFiles();
            for (File f : fs == null ? new File[0] : fs) {
                File g = new File(Samples.DIR, p[1] + "/" + f.getName());
                if (!g.isFile()) {
                    continue;
                }
                DwgDocument x = DwgReader.defaultReader().open(Files.readAllBytes(f.toPath()));
                DwgDocument y = DwgReader.defaultReader().open(Files.readAllBytes(g.toPath()));
                DwgDocument z = DwgReader.defaultReader().open(new DwgFileWriter(y.version()).write(x));
                for (io.dwg.entities.concrete.DwgMLeaderStyle s : y.objects(io.dwg.entities.concrete.DwgMLeaderStyle.class)) {
                    String name = f.getName() + " " + p[0] + "->" + p[1] + " " + Long.toHexString(s.handle());
                    io.dwg.entities.concrete.DwgMLeaderStyle u = (io.dwg.entities.concrete.DwgMLeaderStyle) z.objectMap().get(s.handle());
                    compared++;
                    for (String k : s.values().keySet()) {
                        if (!(s.value(k) instanceof io.dwg.core.type.DwgHandleRef)) {
                            assertEquals(String.valueOf(s.value(k)), String.valueOf(u.value(k)), name + " " + k);
                        }
                    }
                    assertEquals(s.xData().size(), u.xData().size(), name + " extended data");
                }
            }
        }
        assertTrue(compared > 100, "only " + compared + " styles compared");
    }

    /**
     * TABLESTYLE (§20.4.101) saved between the format until R2007 (row styles) and R2010+ (cell
     * styles) has AutoCAD's values in that version: every field of AutoCAD's copy of the drawing,
     * colors with their method. Old -> R2010 (where all copies come from one AutoCAD release) and
     * R2010 -> old.
     */
    @Test
    void tableStylesOfAnotherVersionAreThoseOfAutoCADsCopies() throws Exception {
        Samples.assumePresent();
        int compared = 0;
        for (String[] p : new String[][] {{"2007", "2010"}, {"2000", "2010"}, {"2010", "2007"}, {"2010", "2004"}, {"2013", "2000"}}) {
            File[] fs = new File(Samples.DIR, p[0]).listFiles();
            for (File f : fs == null ? new File[0] : fs) {
                File g = new File(Samples.DIR, p[1] + "/" + f.getName());
                if (!g.isFile()) {
                    continue;
                }
                DwgDocument x = DwgReader.defaultReader().open(Files.readAllBytes(f.toPath()));
                DwgDocument y = DwgReader.defaultReader().open(Files.readAllBytes(g.toPath()));
                List<io.dwg.entities.concrete.DwgTableStyle> ys = y.objects(io.dwg.entities.concrete.DwgTableStyle.class);
                if (ys.isEmpty()) {
                    continue;
                }
                DwgDocument z = DwgReader.defaultReader().open(new DwgFileWriter(y.version()).write(x));
                io.dwg.entities.concrete.DwgTableStyle u = (io.dwg.entities.concrete.DwgTableStyle) z.objectMap().get(ys.get(0).handle());
                assertEquals(form(ys.get(0).values()), form(u.values()), f.getName() + " " + p[0] + "->" + p[1]);
                compared++;
            }
        }
        assertTrue(compared > 60, "only " + compared + " styles compared");
    }

    /**
     * ACAD_TABLE of an older file saved as R2010+ (§20.4.96): from the round-trip data of AutoCAD
     * 2008+ (TABLECONTENT and TABLEGEOMETRY) the table has every value of AutoCAD's copy of the
     * drawing; a table without that data keeps its cell texts, rows and columns. An R2010+ table
     * saved in the form until R2007 has every value of AutoCAD's copy too.
     */
    @Test
    void tablesOfOlderFilesAreThoseOfAutoCADsCopies() throws Exception {
        Samples.assumePresent();
        for (String[] p : new String[][] {{"example_2007", "example_2010"}, {"example_2000", "example_2010"},
                {"example_2004", "example_2013"}, {"example_r14", "example_2010"},
                // and back: R2010+ tables in the form until R2007
                {"example_2010", "example_2007"}, {"example_2010", "example_2004"}, {"example_2018", "example_r14"},
                {"example_2018", "example_2007"}, {"example_2013", "example_2007"}}) {
            DwgDocument x = DwgReader.defaultReader().open(Files.readAllBytes(new File(Samples.DIR, p[0] + ".dwg").toPath()));
            DwgDocument y = DwgReader.defaultReader().open(Files.readAllBytes(new File(Samples.DIR, p[1] + ".dwg").toPath()));
            io.dwg.entities.concrete.DwgTable want = y.objects(io.dwg.entities.concrete.DwgTable.class).get(0);
            DwgDocument z = DwgReader.defaultReader().open(new DwgFileWriter(y.version()).write(x));
            io.dwg.entities.concrete.DwgTable got = (io.dwg.entities.concrete.DwgTable) z.objectMap().get(want.handle());
            assertEquals(form(want.values()), form(got.values()), p[0] + " -> " + p[1]);
            assertTrue(z.issues().isEmpty(), p[0] + ": " + z.issues());
        }
        DwgDocument x = DwgReader.defaultReader().open(Files.readAllBytes(new File(Samples.DIR, "2000/TS1.dwg").toPath()));
        io.dwg.entities.concrete.DwgTable old = x.objects(io.dwg.entities.concrete.DwgTable.class).get(0);
        DwgDocument z = DwgReader.defaultReader().open(new DwgFileWriter(io.dwg.core.version.DwgVersion.R2010).write(x));
        io.dwg.entities.concrete.DwgTable got = (io.dwg.entities.concrete.DwgTable) z.objectMap().get(old.handle());
        // an empty cell's text is "" in the older form, none (null) in the R2010 one
        assertEquals(String.valueOf(old.value("CELLTEXTS")).replace("null", ""),
                String.valueOf(got.value("CELLTEXTS")).replace("null", ""));
        assertEquals(old.value("ROWCOUNT"), got.value("ROWCOUNT"));
        assertEquals(old.value("COLUMNCOUNT"), got.value("COLUMNCOUNT"));
        assertTrue(z.issues().isEmpty(), "TS1: " + z.issues());
    }

    /**
     * ARC_DIMENSION (§20.4.19) saved in another version, across R2007 both ways (its text is in
     * the string stream from R2007), has the fields of AutoCAD's copy of the drawing.
     */
    @Test
    void arcDimensionsOfAnotherVersionAreThoseOfAutoCADsCopies() throws Exception {
        Samples.assumePresent();
        int compared = 0;
        for (String[] p : new String[][] {{"2007", "2004"}, {"2004", "2007"}, {"2013", "2000"}, {"2000", "2013"}, {"2018", "2004"}}) {
            DwgDocument x = DwgReader.defaultReader().open(Files.readAllBytes(new File(Samples.DIR, "example_" + p[0] + ".dwg").toPath()));
            DwgDocument y = DwgReader.defaultReader().open(Files.readAllBytes(new File(Samples.DIR, "example_" + p[1] + ".dwg").toPath()));
            DwgDocument z = DwgReader.defaultReader().open(new DwgFileWriter(y.version()).write(x));
            for (io.dwg.entities.concrete.DwgArcDimension want : y.objects(io.dwg.entities.concrete.DwgArcDimension.class)) {
                io.dwg.entities.concrete.DwgArcDimension got = (io.dwg.entities.concrete.DwgArcDimension) z.objectMap().get(want.handle());
                String name = p[0] + " -> " + p[1] + " " + Long.toHexString(want.handle());
                assertEquals(arc(want), arc(got), name);
                compared++;
            }
        }
        assertEquals(5, compared);
    }

    private static String arc(io.dwg.entities.concrete.DwgArcDimension d) {
        return d.text() + " " + d.point10() + d.point13() + d.point14() + d.point15() + d.point16() + d.point17()
                + " " + d.isPartial() + " " + d.startAngle() + " " + d.endAngle() + " " + d.hasLeader()
                + " " + d.actualMeasurement() + " " + d.textMidpoint() + " " + d.point12() + " " + d.flags1()
                + " " + d.dimStyleHandle() + " " + d.blockHandle() + " " + d.layerHandle();
    }

    /** Values as text, with the method of colors and handles as numbers. */
    private static String form(Object o) {
        if (o instanceof Map) {
            StringBuilder b = new StringBuilder("{");
            for (Map.Entry<?, ?> e : ((Map<?, ?>) o).entrySet()) {
                b.append(e.getKey()).append('=').append(form(e.getValue())).append(", ");
            }
            return b.append('}').toString();
        }
        if (o instanceof List) {
            StringBuilder b = new StringBuilder("[");
            for (Object e : (List<?>) o) {
                b.append(form(e)).append(", ");
            }
            return b.append(']').toString();
        }
        if (o instanceof io.dwg.core.type.CmColor) {
            io.dwg.core.type.CmColor c = (io.dwg.core.type.CmColor) o;
            return "color " + c.getColorIndex() + "/" + (c.getColorType() & 0xFF) + "/" + c.getRgb();
        }
        if (o instanceof io.dwg.core.type.DwgHandleRef) {
            return "handle " + Long.toHexString(((io.dwg.core.type.DwgHandleRef) o).rawHandle());
        }
        if (o instanceof int[]) {
            return java.util.Arrays.toString((int[]) o);
        }
        if (o instanceof double[]) {
            return java.util.Arrays.toString((double[]) o);
        }
        return String.valueOf(o);
    }

    /**
     * Objects written without a record are padded as AutoCAD pads them (decision 28 of the design):
     * converted between R2013 and R2018 (maintenance 4: zeros), many come out byte for byte as in
     * AutoCAD's copy in that version (with their handle codes, decision 35, too). With zero padding
     * everywhere, R2018 -> R2013 gave 17.
     */
    @Test
    void objectsWrittenWithoutARecordArePaddedAsAutoCADDoes() throws Exception {
        Samples.assumePresent();
        // owners as offsets when the offset is the smaller value, EED code pages high byte first (decision 37);
        // objects without a frame in the version written are left out, not proxies (decision 54), and the
        // dictionaries that held them differ from AutoCAD's, which converts them; materials and classes of the same data are converted (decisions 55-57)
        assertTrue(sameAsAutoCAD("2018", "2013", io.dwg.core.version.DwgVersion.R2013) >= 2059);
        assertTrue(sameAsAutoCAD("2013", "2018", io.dwg.core.version.DwgVersion.R2018) >= 2059);
        // texts ended by a NUL and null extension dictionaries left out (decision 36)
        // and the 64-flag, R2007 code page, LAYOUT type codes, defaults and CMC methods (decision 38)
        assertTrue(sameAsAutoCAD("2000", "2004", io.dwg.core.version.DwgVersion.R2004) >= 1983);
        assertTrue(sameAsAutoCAD("2004", "2000", io.dwg.core.version.DwgVersion.R2000) >= 1989);   // links as owners (decision 40)
        assertTrue(sameAsAutoCAD("2007", "2004", io.dwg.core.version.DwgVersion.R2004) >= 2415);
        assertTrue(sameAsAutoCAD("2004", "2007", io.dwg.core.version.DwgVersion.R2007) >= 2413);
    }

    /**
     * Types with a fixed code from one version and a class before it (TypeCodes): saved as R14,
     * an R2000 drawing gets the classes LWPOLYLINE, HATCH and XRECORD at the end of its list and
     * its objects of those types and its layouts are written by class; saved as R2000 again they
     * leave the list and XRECORD has its fixed code, while LAYOUT keeps its class; R2004 has fixed codes.
     */
    @Test
    void typesAreWrittenByClassOrFixedCodeAsAutoCADDoes() throws Exception {
        Samples.assumePresent();
        DwgDocument r2000 = DwgReader.defaultReader().open(Files.readAllBytes(new File(Samples.DIR, "2000/Leader.dwg").toPath()));
        DwgDocument r14 = DwgReader.defaultReader().open(new DwgFileWriter(io.dwg.core.version.DwgVersion.R14).write(r2000));
        List<io.dwg.sections.classes.DwgClassDefinition> classes = r14.customClasses();
        int n = classes.size();
        assertEquals("LWPOLYLINE", classes.get(n - 3).dxfRecordName());
        assertEquals("HATCH", classes.get(n - 2).dxfRecordName());
        assertEquals("XRECORD", classes.get(n - 1).dxfRecordName());
        assertEquals(java.util.Collections.singleton(classes.get(n - 1).classNumber()), typeCodes(r14, "XRECORD"));
        assertTrue(typeCodes(r14, "LAYOUT").iterator().next() >= 500);
        DwgDocument back = DwgReader.defaultReader().open(new DwgFileWriter(io.dwg.core.version.DwgVersion.R2000).write(r14));
        assertEquals(r2000.customClasses().size(), back.customClasses().size());
        assertEquals(java.util.Collections.singleton(0x4F), typeCodes(back, "XRECORD"));
        assertTrue(typeCodes(back, "LAYOUT").iterator().next() >= 500);
        DwgDocument r2004 = DwgReader.defaultReader().open(new DwgFileWriter(io.dwg.core.version.DwgVersion.R2004).write(r14));
        assertEquals(java.util.Collections.singleton(0x52), typeCodes(r2004, "LAYOUT"));
    }

    private static java.util.Set<Integer> typeCodes(DwgDocument doc, String type) {
        java.util.Set<Integer> out = new java.util.TreeSet<>();
        for (io.dwg.entities.DwgObject o : doc.objectMap().values()) {
            if (o.objectType().name().equals(type)) {
                out.add(o.rawTypeCode());
            }
        }
        return out;
    }

    /**
     * A fit point spline of R2013+ (stored scenario 1, flags 9) saved before R2013 keeps its fit
     * points (scenario 2), and an earlier one saved as R2013+ gets the flags AutoCAD gives it: both
     * byte for byte as AutoCAD's copies (Spline.dwg).
     */
    @Test
    void splinesKeepTheirFitPointsAcrossR2013() throws Exception {
        Samples.assumePresent();
        for (String[] p : new String[][] {{"2013", "2000"}, {"2018", "2004"}, {"2004", "2013"}}) {
            io.dwg.core.version.DwgVersion v = io.dwg.core.version.DwgVersion.valueOf("R" + p[1]);
            byte[] written = new DwgFileWriter(v).write(DwgReader.defaultReader().open(
                    Files.readAllBytes(new File(Samples.DIR, p[0] + "/Spline.dwg").toPath())));
            io.dwg.entities.concrete.DwgSpline ours = DwgReader.defaultReader().open(written)
                    .objects(io.dwg.entities.concrete.DwgSpline.class).get(0);
            io.dwg.entities.concrete.DwgSpline theirs = DwgReader.defaultReader().open(
                    Files.readAllBytes(new File(Samples.DIR, p[1] + "/Spline.dwg").toPath()))
                    .objects(io.dwg.entities.concrete.DwgSpline.class).get(0);
            assertEquals(theirs.fitPoints().size(), ours.fitPoints().size(), p[0] + " -> " + p[1]);
            assertEquals(theirs.scenario(), ours.scenario(), p[0] + " -> " + p[1]);
            assertEquals(theirs.flags(), ours.flags(), p[0] + " -> " + p[1]);
            assertEquals(theirs.knotParameter(), ours.knotParameter(), p[0] + " -> " + p[1]);
        }
    }

    /** Locked attribute positions (R2007+, gh209_1.dwg) are read into the model; saved as R2004 they are reported. */
    @Test
    void attributeLockPositionsAreKept() throws Exception {
        Samples.assumePresent();
        DwgDocument doc = DwgReader.defaultReader().open(Files.readAllBytes(new File(Samples.DIR, "2010/gh209_1.dwg").toPath()));
        long locked = doc.objects(io.dwg.entities.concrete.DwgAttrib.class).stream()
                .filter(io.dwg.entities.concrete.DwgAttrib::isLockPosition).count();
        assertTrue(locked > 0, "no locked attribute");
        DwgFileWriter writer = new DwgFileWriter(io.dwg.core.version.DwgVersion.R2004);
        writer.write(doc);
        assertTrue(writer.lost().stream().anyMatch(l -> l.startsWith("attribute lock position")), writer.lost().toString());
    }

    /** A true color of an R2004+ header variable (HatchG.dwg's CECOLOR) saved before R2004 is reported. */
    @Test
    void headerTrueColorsSavedAsIndexesAreReported() throws Exception {
        Samples.assumePresent();
        DwgFileWriter writer = new DwgFileWriter(io.dwg.core.version.DwgVersion.R2000);
        writer.write(DwgReader.defaultReader().open(Files.readAllBytes(new File(Samples.DIR, "2004/HatchG.dwg").toPath())));
        assertTrue(writer.lost().contains("header variable colors written as their color index: [CECOLOR]"), writer.lost().toString());
    }

    /** The code page of an R2007 file is read from its metadata (spec §5.2), as for the other versions. */
    @Test
    void theCodePageOfAnR2007FileIsRead() throws Exception {
        Samples.assumePresent();
        DwgDocument doc = DwgReader.defaultReader().open(Files.readAllBytes(new File(Samples.DIR, "2007/Arc.dwg").toPath()));
        assertEquals(30, doc.codePage());
    }

    /** How many objects of the {@code from} drawings saved as {@code to} have the bytes of AutoCAD's copy. */
    private static int sameAsAutoCAD(String from, String to, io.dwg.core.version.DwgVersion v) throws Exception {
        int same = 0;
        File[] fs = new File(Samples.DIR, from).listFiles();
        for (File f : fs == null ? new File[0] : fs) {
            File g = new File(Samples.DIR, to + "/" + f.getName());
            if (!g.isFile()) {
                continue;
            }
            byte[] w = new DwgFileWriter(v).write(DwgReader.defaultReader().open(Files.readAllBytes(f.toPath())));
            byte[] r = Files.readAllBytes(g.toPath());
            DwgDocument dw = DwgReader.defaultReader().open(w);
            DwgDocument dr = DwgReader.defaultReader().open(r);
            byte[] ow = v.from(io.dwg.core.version.DwgVersion.R2004) ? ObjectRoundTrip.objectsSection(w, v) : w;
            byte[] or = v.from(io.dwg.core.version.DwgVersion.R2004) ? ObjectRoundTrip.objectsSection(r, v) : r;
            Map<Long, Long> at = new java.util.HashMap<>();
            for (io.dwg.sections.handles.HandleEntry e : dw.handleRegistry().sortedEntries()) {
                at.put(e.handle(), e.offset());
            }
            for (io.dwg.sections.handles.HandleEntry e : dr.handleRegistry().sortedEntries()) {
                Long a = at.get(e.handle());
                boolean r2010 = v.from(io.dwg.core.version.DwgVersion.R2010);
                if (a != null && java.util.Arrays.equals(ObjectRoundTrip.original(or, (int) e.offset(), r2010),
                        ObjectRoundTrip.original(ow, (int) (long) a, r2010))) {
                    same++;
                }
            }
        }
        return same;
    }
}
