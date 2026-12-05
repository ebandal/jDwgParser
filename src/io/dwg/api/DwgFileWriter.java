package io.dwg.api;

import java.io.ByteArrayOutputStream;
import java.nio.charset.Charset;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import io.dwg.core.io.EncodingRecord;
import io.dwg.core.type.DwgHandleRef;
import io.dwg.core.util.DwgStringDecoder;
import io.dwg.core.version.DwgVersion;
import io.dwg.entities.AbstractDwgObject;
import io.dwg.entities.DwgObject;
import io.dwg.entities.concrete.DwgAppId;
import io.dwg.format.r2000.R2000FileLayout;
import io.dwg.format.r2000.R2000FileParts;
import io.dwg.format.r2000.R2000SecondHeader;
import io.dwg.sections.appdata.AuxHeader;
import io.dwg.sections.classes.ClassesSectionParser;
import io.dwg.sections.handles.HandleEntry;
import io.dwg.sections.handles.HandlesSectionParser;
import io.dwg.sections.header.HeaderSectionParser;
import io.dwg.sections.header.HeaderVariables;
import io.dwg.sections.objects.ObjectEncoder;
import io.dwg.sections.objects.ObjectWriteContext;

/**
 * Writes a document as a DWG file of R13, R14, R2000, R2004, R2007, R2010, R2013 or R2018, its
 * own version or another one.
 * <pre>
 *   DwgFileWriter writer = new DwgFileWriter(DwgVersion.R2004);
 *   byte[] file = writer.write(DwgReader.defaultReader().open(path));
 *   writer.leftOut();    // objects the version written cannot hold, left out
 *   writer.lost();       // values it has no place for
 * </pre>
 * Into another version, the header variables, tables and objects are written in the forms of
 * that version, with the values AutoCAD's copies of the samples in that version have where the
 * drawing has none. An object the version written has no form for is left out, with what it
 * owns, and named by {@link #leftOut}; references to it are written as null
 * ({@link #nulledReferences}). A writer is for one document: its reports are those of the last
 * {@link #write}.
 *
 * <p>Each part is written from the model: the file header (§3.2), the header variables (§9),
 * the classes (§10), the objects (§20), the object map (§23), the object free space (§21), the
 * second header (§26), the template (§22), the preview images (§14) and the AuxHeader (§27: the
 * fields of the drawing from it, the others as the file had them, see {@link AuxHeader}). A
 * document read with {@link DwgReader#keepEncodings} has its file's layout and encodings, and
 * comes out byte for byte as the file was.
 */
public final class DwgFileWriter {

    /** The handles of the second header (§26), from the header variables, in their order. */
    private static final String[] SECOND_HEADER_HANDLES = {
        "HANDSEED", "BLOCK_CONTROL_OBJECT", "LAYER_CONTROL_OBJECT", "STYLE_CONTROL_OBJECT",
        "LINETYPE_CONTROL_OBJECT", "VIEW_CONTROL_OBJECT", "UCS_CONTROL_OBJECT", "VPORT_CONTROL_OBJECT",
        "APPID_CONTROL_OBJECT", "DIMSTYLE_CONTROL_OBJECT", "VIEWPORT_ENTITY_HEADER_CONTROL_OBJECT",
        "DICTIONARY_NAMED_OBJECTS", "DICTIONARY_ACAD_MLINESTYLE", "DICTIONARY_ACAD_GROUP",
    };

    /** Objects that could not be written (decision (a): left out and reported). */
    private final List<String> leftOut = new ArrayList<>();

    public List<String> leftOut() { return leftOut; }

    private final List<String> nulled = new ArrayList<>();

    /**
     * References in the data of written objects to objects that are not written: they are
     * written as null. One line per object: its type and handle, and the handles referred to.
     */
    public List<String> nulledReferences() { return nulled; }

    private final List<String> lost = new ArrayList<>();

    private final List<String> proxies = new ArrayList<>();

    /**
     * Objects written as proxies (decision (b) of the design, with {@link #wrapAsProxies}): kept
     * as the bytes of another version, which the written one has no frame for. One line per
     * object: its class and handle.
     */
    public List<String> wrappedAsProxies() { return proxies; }

    private boolean wrapAsProxies;

    /**
     * Whether an object kept as the bytes of another version, which the written one has no frame
     * for, is written as an ACAD_PROXY_OBJECT (an entity: ACAD_PROXY_ENTITY) holding those bytes
     * ({@code true}), or left out ({@code false}, the default; {@link #leftOut} names it). The
     * proxies of the samples hold their data in DXF form, not as the bytes of a version, and a
     * drawing saved to an older version has these classes as objects of that version, not as
     * proxies: a proxy of the bytes is not one a reader of the version can be expected to take.
     */
    public DwgFileWriter wrapAsProxies(boolean wrap) {
        this.wrapAsProxies = wrap;
        return this;
    }

    /**
     * What the written version cannot hold: per kind of value, how many objects had it (R2000
     * lineweights and plot styles in R13/R14 ...), and the header variables of the drawing's
     * version that the written one does not have, or that it has and the drawing does not (those
     * are written with a default value).
     */
    public List<String> lost() { return lost; }

    /** The version written. */
    private final DwgVersion target;

    /** A writer of R2000 files. */
    public DwgFileWriter() {
        this(DwgVersion.R2000);
    }

    /**
     * A writer of {@code target} files: R13, R14 or R2000 (the file structure of spec §3), R2004,
     * R2010, R2013 or R2018 (the container of spec chapter 4) or R2007 (chapter 5).
     *
     * @throws IllegalArgumentException for a version before R13
     */
    public DwgFileWriter(DwgVersion target) {
        if (!target.from(DwgVersion.R13)) {
            throw new IllegalArgumentException(target + " is not R13–R2018");
        }
        this.target = target;
    }

    /**
     * The file of {@code doc} in the version of this writer. What could not be written is in
     * {@link #leftOut}, {@link #lost}, {@link #nulledReferences} and {@link #created} afterwards.
     *
     * @throws Exception when the document cannot be written (its parts are not of a form this
     *         library writes)
     */
    public byte[] write(DwgDocument doc) throws Exception {
        if (target.from(DwgVersion.R2004)) {
            return writeR2004(doc);                // the container of chapter 4 (R2004, R2010–R2018) or 5 (R2007)
        }
        R2000FileLayout layout = doc.fileLayout() != null && doc.version() == target ? doc.fileLayout() : null;
        if (layout == null) {
            layout = R2000FileLayout.standard(target);
        }
        Charset charset = DwgStringDecoder.charsetForDwgCodePage(doc.codePage());
        layoutUsed = layout;
        ObjectWriteContext context = prepare(doc, charset);
        HeaderVariables header = forTarget(doc, withoutLeftOut(doc.header(), context), context);
        // the maintenance version of the file read, if it was an R2000 file
        int maintenance = doc.version() == target ? doc.maintenanceVersion() : layout.standardMaintenance();
        context.setTargetMaintenance(maintenance);

        ByteArrayOutputStream out = new ByteArrayOutputStream();
        long[][] sections = new long[6][];
        long imageSeeker = 0;
        long objectsAddress = 0;
        List<HandleEntry> map = new ArrayList<>();
        int headerSize = 0;
        for (R2000FileLayout.Part part : layout.parts()) {
            long at = out.size();
            byte[] b;
            switch (part.kind) {
                case FILE_HEADER:
                    headerSize = R2000FileParts.fileHeaderSize(layout.locatorCount());
                    b = new byte[headerSize];               // filled in at the end
                    break;
                case AUX_HEADER: {
                    // the fields the drawing has come from it; the others as the file had them
                    AuxHeader aux = AuxHeader.read(part.bytes);
                    if (aux == null) {
                        aux = AuxHeader.standard();
                    }
                    Object seed = header.get("HANDSEED");
                    b = aux.write(layout.applicationVersion(), maintenance, doc.saveCount(),
                            integer(header, "TDCREATE_DAY"), integer(header, "TDCREATE_MS"),
                            integer(header, "TDUPDATE_DAY"), integer(header, "TDUPDATE_MS"),
                            seed instanceof DwgHandleRef ? ((DwgHandleRef) seed).rawHandle() : 0);
                    sections[5] = new long[] {at, b.length};
                    break;
                }
                case IMAGE:
                    // without images an empty image area (not yet checked against a file)
                    b = (doc.preview() != null ? doc.preview() : new io.dwg.sections.appdata.PreviewImages()).write(at);
                    imageSeeker = at;
                    break;
                case HEADER_VARIABLES:
                    b = HeaderSectionParser.write(header, target, doc.sectionEncodings().get("AcDb:Header"), charset);
                    sections[0] = new long[] {at, b.length};
                    break;
                case CLASSES:
                    b = ClassesSectionParser.write(targetClasses, target,
                            targetClasses.equals(doc.customClasses()) ? doc.sectionEncodings().get("AcDb:Classes") : null, charset);
                    sections[1] = new long[] {at, b.length};
                    break;
                case OBJECTS:
                    objectsAddress = at;
                    b = objects(doc, context, at, map);
                    break;
                case OBJECT_MAP:
                    map.sort(Comparator.comparingLong(HandleEntry::handle));
                    b = HandlesSectionParser.write(map, layout == doc.fileLayout() ? layout.objectMapSections() : null);
                    sections[2] = new long[] {at, b.length};
                    break;
                case OBJECT_FREE_SPACE:
                    b = R2000FileParts.objectFreeSpace(layout, map.size() + 3, integer(header, "TDUPDATE_DAY"),
                            integer(header, "TDUPDATE_MS"), objectsAddress);
                    sections[3] = new long[] {at, b.length};
                    break;
                case SECOND_HEADER: {
                    long[] handles = new long[SECOND_HEADER_HANDLES.length];
                    for (int i = 0; i < handles.length; i++) {
                        Object h = header.get(SECOND_HEADER_HANDLES[i]);
                        handles[i] = h instanceof DwgHandleRef ? ((DwgHandleRef) h).rawHandle() : 0;
                    }
                    b = R2000SecondHeader.write(target, at, sections, handles, layout);
                    break;
                }
                case TEMPLATE: {
                    Object d = header.get("TEMPLATEDESCRIPTION");
                    byte[] description = d == null ? new byte[0] : d.toString().getBytes(charset);
                    b = R2000FileParts.template(description, integer(header, "MEASUREMENT"));
                    sections[4] = new long[] {at, b.length};
                    break;
                }
                case BYTES:
                default:
                    b = part.bytes;
            }
            out.write(b, 0, b.length);
        }
        report(doc, context);
        reportHeaderVariables(doc);
        byte[] file = out.toByteArray();
        byte[] fileHeader = R2000FileParts.fileHeader(target, layout, imageSeeker, maintenance, doc.codePage(), sections);
        System.arraycopy(fileHeader, 0, file, 0, headerSize);
        return file;
    }

    /**
     * The AuxHeader (§27) of a standard R2004 file: the fields that do not come from the drawing
     * as in Arc.dwg, the most common values of the 22 R2004 samples (MAGIC FF 77 01 and the
     * versions 31/8 and 22/46 in 15; what the other fields mean is unknown). Not yet checked
     * against a file written this way.
     */
    private static final String R2004_AUX_HEADER =
            "ff77011f00080033000000ffffffff24000b000000000016002e0016002e00040065050601b11d000001"
            + "000000000000000000000000000001010101000100db7c2500fed1d300fb7c2500c2498a01610200"
            + "000000000000002b000000000000000000000000003300000000000000000000000000000000000000";

    /**
     * The object free space (§21) of a standard R2004 file: the 0x35 bytes all 22 R2004 samples
     * have, the update time (at 8 and 12) from the drawing.
     */
    private static final String R2004_OBJECT_FREE_SPACE =
            "0000ffff0000ffff00000000000000000000000004320000000000000064000000000000000002000000"
            + "000000ffffffff00000000";

    /** The AuxHeader of a standard R2018 file: as Arc.dwg of the R2018 samples (17 of 19 have its versions). */
    private static final String R2018_AUX_HEADER =
            "ff77012100040033000000ffffffff3300000000000000210004002100040005009308050093080000010000"
            + "00000000000000000000000000000000000000db7c2500fed1d3006a822500903589021f0200000000000000"
            + "0033000000000000000000000000003300000000000000000000000000000000000000000000000000";

    /**
     * The object free space of a standard R2010+ file: the 0x59 bytes of the samples (all 56
     * agree but in the first 8 bytes, 0 in 53, and the number at 8, near the number of objects),
     * the number of objects at 8, the update time at 16.
     */
    private static final String R2010_OBJECT_FREE_SPACE =
            "0000000000000000000000000000000000000000000000000432000000000000000000000000000000640000"
            + "0000000000000000000000000000020000000000000000000000000000ffffffff0000000000000000000000"
            + "00";

    /** The revision history (§18) of all 22 R2004 samples (the spec says ODA writes 0, 0, 0). */
    private static final String R2004_REVISION_HISTORY = "00000000000000000100000000000000";

    /** {@code written}, then the bytes of {@code old} after its length (when {@code old} is longer). */
    private static byte[] withTail(byte[] written, byte[] old) {
        if (written == null || old == null || old.length <= written.length) {
            return written;
        }
        byte[] out = old.clone();
        System.arraycopy(written, 0, out, 0, written.length);
        return out;
    }

    /**
     * The maintenance version in the file header of a standard file: R2004 0x68 (22 of 22
     * samples), R2007 0x32 (18 of 19), R2010 0x6D (15 of 18), R2013 8 (15 of 19), R2018 4 (17 of 19).
     */
    private static int standardMaintenance(DwgVersion v) {
        return v == DwgVersion.R2007 ? 0x32 : v == DwgVersion.R2010 ? 0x6D : v == DwgVersion.R2013 ? 8
                : v.from(DwgVersion.R2018) ? 4 : R2004_MAINTENANCE;
    }

    /** The maintenance version in the file header of a standard R2004 file (22 of 22 samples). */
    private static final int R2004_MAINTENANCE = 0x68;

    /**
     * An R2004 file (spec chapter 4): the header variables, classes, objects, handles, AuxHeader,
     * template and object free space from the model. A document read from an R2004 file with
     * {@link DwgReader#keepEncodings} keeps its file's container and the other sections (preview,
     * summary information, application information, file dependencies, revision history ...)
     * as the file had them; any other document gets {@link io.dwg.format.r2004.R2004FileLayout#standard}
     * with the preview images of the drawing and a summary information of its times.
     */
    private byte[] writeR2004(DwgDocument doc) throws Exception {
        boolean sameVersion = doc.version() == target;
        io.dwg.format.common.SectionContainer container = sameVersion ? doc.container() : null;
        boolean standard = container == null;
        int maintenance = sameVersion ? doc.maintenanceVersion() : R2004_MAINTENANCE;
        if (standard && !sameVersion) {
            // a drawing saved in the version it was read from keeps its maintenance version (AutoCAD
            // writes R2018 files of maintenance 0 now, 99 of 99 copies; the R2018 samples 4 or 0),
            // on which the object padding depends (see ObjectWriteContext.padding)
            maintenance = standardMaintenance(target);
        }
        Charset charset = DwgStringDecoder.charsetForDwgCodePage(doc.codePage());
        byte[] dependencies = standard ? carriedFileDependencies(doc, charset) : null;
        // the data storage (ACIS models) of an R2013+ file, carried into R2013+: its records are by handle
        byte[] storage = standard && target.from(DwgVersion.R2013) && doc.version().from(DwgVersion.R2013)
                ? doc.dataStorageSection() : null;
        io.dwg.format.r2004.R2004FileLayout standardLayout = null;
        if (standard && target != DwgVersion.R2007) {
            standardLayout = io.dwg.format.r2004.R2004FileLayout.standard(target, doc.codePage(), maintenance,
                    dependencies != null, storage != null);
            container = standardLayout;
        }
        layoutUsed = null;
        ObjectWriteContext context = prepare(doc, charset);
        context.setTargetMaintenance(maintenance);
        HeaderVariables header = forTarget(doc, withoutLeftOut(doc.header(), context), context);
        Map<String, byte[]> sections = new HashMap<>();
        // the records of another version's file do not fit the values of this one
        sections.put("AcDb:Header", HeaderSectionParser.write(header, target,
                sameVersion ? doc.sectionEncodings().get("AcDb:Header") : null, charset));
        sections.put("AcDb:Classes", ClassesSectionParser.write(sameVersion ? doc.customClasses() : r2004Classes(doc),
                target, sameVersion ? doc.sectionEncodings().get("AcDb:Classes") : null, charset));

        // the objects section starts with the RL 0x0DCA (as R2000 files after the classes); the
        // object map gives offsets within the section
        List<HandleEntry> map = new ArrayList<>();
        containerGaps = standard ? null : gaps(doc, container.sectionData("AcDb:AcDbObjects"));
        byte[] objects = objects(doc, context, 4, map);
        byte[] tail = containerGaps == null ? null : containerGaps.get(Long.MIN_VALUE);
        if (tail != null) {
            byte[] longer = java.util.Arrays.copyOf(objects, objects.length + tail.length);
            System.arraycopy(tail, 0, longer, objects.length, tail.length);
            objects = longer;                       // the bytes the section had after its last object
        }
        byte[] section = new byte[4 + objects.length];
        section[0] = (byte) 0xCA;
        section[1] = 0x0D;
        System.arraycopy(objects, 0, section, 4, objects.length);
        sections.put("AcDb:AcDbObjects", section);
        map.sort(Comparator.comparingLong(HandleEntry::handle));
        byte[] oldHandles = standard ? null : container.sectionData("AcDb:Handles");
        sections.put("AcDb:Handles", HandlesSectionParser.write(map,
                oldHandles == null ? null : HandlesSectionParser.sectionCounts(oldHandles)));

        byte[] auxBytes = standard ? hex(target.from(DwgVersion.R2018) ? R2018_AUX_HEADER : R2004_AUX_HEADER)
                : container.sectionData("AcDb:AuxHeader");
        // 123 bytes (R2018: 129); a file's R2018 AuxHeader is kept as it was
        AuxHeader aux = standard || auxBytes == null || auxBytes.length == AuxHeader.SIZE ? AuxHeader.read(auxBytes) : null;
        if (aux != null) {
            Object seed = header.get("HANDSEED");
            sections.put("AcDb:AuxHeader", aux.write((int) aux.get("VERSION"), maintenance, doc.saveCount(),
                    integer(header, "TDCREATE_DAY"), integer(header, "TDCREATE_MS"),
                    integer(header, "TDUPDATE_DAY"), integer(header, "TDUPDATE_MS"),
                    seed instanceof DwgHandleRef ? ((DwgHandleRef) seed).rawHandle() : 0));
        }
        Object d = header.get("TEMPLATEDESCRIPTION");
        String description = d == null ? "" : d.toString();
        byte[] oldTemplate = standard ? null : container.sectionData("AcDb:Template");
        Object[] old = oldTemplate == null ? null : R2000FileParts.readTemplate(oldTemplate, target, charset);
        if (old != null && old[0].equals(description) && old[1].equals(integer(header, "MEASUREMENT"))) {
            sections.put("AcDb:Template", oldTemplate);      // as it was (an empty description may be a NUL)
        } else if (standard && description.isEmpty() && (target == DwgVersion.R2007 || target == DwgVersion.R2010
                || target == DwgVersion.R2013)) {
            // R2007–R2013 samples (56 of 56): an empty description is one NUL character
            int m = integer(header, "MEASUREMENT");
            sections.put("AcDb:Template", new byte[] {1, 0, 0, 0, (byte) m, (byte) (m >> 8)});
        } else {
            byte[] text = target.usesUnicode() ? description.getBytes(java.nio.charset.StandardCharsets.UTF_16LE)
                    : description.getBytes(charset);
            byte[] t = R2000FileParts.template(text, integer(header, "MEASUREMENT"));
            if (target.usesUnicode()) {
                t[0] = (byte) description.length();          // R2007+: the length in characters
                t[1] = (byte) (description.length() >> 8);
            }
            sections.put("AcDb:Template", t);
        }
        byte[] free = !standard ? container.sectionData("AcDb:ObjFreeSpace")
                : target.from(DwgVersion.R2010) ? hex(R2010_OBJECT_FREE_SPACE) : hex(R2004_OBJECT_FREE_SPACE);
        if (standard && target.from(DwgVersion.R2010)) {
            java.nio.ByteBuffer.wrap(free).order(java.nio.ByteOrder.LITTLE_ENDIAN).putLong(8, map.size());
        }
        int timeAt = target.from(DwgVersion.R2010) ? 16 : 8;
        if (free != null && free.length >= timeAt + 8) {
            // §21: the update time at 8 and 12 (R2010+: at 16 and 20, the samples' 0x59 bytes);
            // the other fields as they were (R2004 files have 0xFFFF0000 where R2000 files have
            // the object count, and 0 for the objects' address)
            free = free.clone();
            java.nio.ByteBuffer bb = java.nio.ByteBuffer.wrap(free).order(java.nio.ByteOrder.LITTLE_ENDIAN);
            long time = integer(header, "TDUPDATE_DAY") * 86400000L + integer(header, "TDUPDATE_MS")
                    + (standard ? 0 : container.freeSpaceTimeOffset());     // as far from TDUPDATE as the file had it
            bb.putInt(timeAt, (int) Math.floorDiv(time, 86400000L));
            bb.putInt(timeAt + 4, (int) Math.floorMod(time, 86400000L));
            sections.put("AcDb:ObjFreeSpace", free);
        }
        report(doc, context);
        reportHeaderVariables(doc);
        if (!standard) {
            // the bytes a section of the file had after what is written from the model (R2018
            // header sections have other data after their end sentinel)
            for (String name : new String[] {"AcDb:Header", "AcDb:Classes", "AcDb:Handles"}) {
                sections.put(name, withTail(sections.get(name), container.sectionData(name)));
            }
            return container.write(sections);
        }
        sections.put("AcDb:RevHistory", hex(R2004_REVISION_HISTORY));
        if (dependencies != null) {
            sections.put("AcDb:FileDepList", dependencies);
        }
        if (storage != null) {
            sections.put("AcDb:AcDsPrototype_1b", storage);
        }
        sections.put("AcDb:SummaryInfo", summaryInfo(header, target));
        // the images give their addresses in the file (§14.2), known once the pages are placed;
        // the size of the section does not depend on them
        io.dwg.sections.appdata.PreviewImages preview = doc.preview() != null ? doc.preview()
                : new io.dwg.sections.appdata.PreviewImages();
        sections.put("AcDb:Preview", preview.write(0));
        if (target == DwgVersion.R2007) {
            Object update = header.get("TDUPDATE_MS");
            long seed = (long) integer(header, "TDUPDATE_DAY") << 32 | (update instanceof Number ? ((Number) update).intValue() & 0xFFFFFFFFL : 0);
            io.dwg.format.r2007.R2007FileLayout layout = io.dwg.format.r2007.R2007FileLayout.standard(
                    doc.codePage(), maintenance, seed, sections);
            layout.write(sections);
            sections.put("AcDb:Preview", preview.write(layout.dataAddress("AcDb:Preview")));
            return io.dwg.format.r2007.R2007FileLayout.standard(doc.codePage(), maintenance, seed, sections).write(sections);
        }
        container.write(sections);
        sections.put("AcDb:Preview", preview.write(standardLayout.dataAddress("AcDb:Preview")));
        return container.write(sections);
    }

    /**
     * The AcDb:FileDepList of the file the drawing was read from (R2004+), its strings in the form
     * of the version written; null without one. AutoCAD's copies of a drawing in the versions
     * have the same list (R2007-R2013 byte for byte, R2004 with 8-bit strings).
     */
    private byte[] carriedFileDependencies(DwgDocument doc, Charset charset) {
        if (doc.version() == null || !doc.version().from(DwgVersion.R2004)) {
            return null;
        }
        return io.dwg.sections.appdata.FileDependencies.convert(doc.fileDependencies(), doc.version().usesUnicode(),
                target.usesUnicode(), charset);
    }

    /**
     * The classes of a drawing of an earlier version, for R2004 (§10.2): with the number of
     * written objects of each class as its instance count; DWG and maintenance version 0 (a
     * sample has that for a class it has no objects of: not yet checked against a file for
     * classes with objects).
     */
    private List<io.dwg.sections.classes.DwgClassDefinition> r2004Classes(DwgDocument doc) {
        Map<Integer, Integer> count = new HashMap<>();
        for (DwgObject o : doc.objectMap().values()) {
            if (!reasons.containsKey(o.handle())) {
                // by class: AutoCAD counts the LAYOUT objects it writes with the fixed code (R2004-R2013 samples)
                count.merge(io.dwg.sections.objects.TypeCodes.classNumber(o, doc.classRegistry(), targetRegistry), 1, Integer::sum);
            }
        }
        for (DwgObject o : created) {
            count.merge(o.rawTypeCode(), 1, Integer::sum);
        }
        List<io.dwg.sections.classes.DwgClassDefinition> out = new ArrayList<>();
        for (io.dwg.sections.classes.DwgClassDefinition c : targetClasses) {
            io.dwg.sections.classes.DwgClassDefinition d = new io.dwg.sections.classes.DwgClassDefinition();
            d.setClassNumber(c.classNumber());
            d.setVersion(c.version());
            d.setApplicationName(c.applicationName());
            d.setCppClassName(c.cppClassName());
            d.setDxfRecordName(c.dxfRecordName());
            d.setWasAZombie(c.wasAZombie());
            d.setAnEntity(c.isEntity());
            d.setInstanceCount(count.getOrDefault(c.classNumber(), 0));
            out.add(d);
        }
        return out;
    }

    /**
     * The summary information (§13) of a drawing without one: the eight strings empty (a length
     * of 1 and the 0 byte, as the samples have them), the editing time from TDINDWG, the creation
     * and update times from TDCREATE and TDUPDATE (as in the 22 R2004 samples), no properties,
     * and the two Int32 0.
     */
    private static byte[] summaryInfo(HeaderVariables header, DwgVersion v) {
        // R2007+: the strings in UTF-16, the count with the NUL (the samples: 01 00 00 00 when empty)
        int empty = v.usesUnicode() ? 4 : 3;
        java.nio.ByteBuffer b = java.nio.ByteBuffer.allocate(8 * empty + 3 * 8 + 2 + 8).order(java.nio.ByteOrder.LITTLE_ENDIAN);
        for (int i = 0; i < 8; i++) {
            b.putShort((short) 1);
            if (v.usesUnicode()) {
                b.putShort((short) 0);
            } else {
                b.put((byte) 0);
            }
        }
        for (String time : new String[] {"TDINDWG", "TDCREATE", "TDUPDATE"}) {
            b.putInt(integer(header, time + "_DAY")).putInt(integer(header, time + "_MS"));
        }
        b.putShort((short) 0).putInt(0).putInt(0);
        return b.array();
    }

    private static byte[] hex(String s) {
        byte[] b = new byte[s.length() / 2];
        for (int i = 0; i < b.length; i++) {
            b[i] = (byte) Integer.parseInt(s.substring(2 * i, 2 * i + 2), 16);
        }
        return b;
    }

    /** The header variables of the drawing's version the written version does not have. */
    private void reportHeaderVariables(DwgDocument doc) {
        if (doc.version() == target || doc.version() == null) {
            return;
        }
        List<String> gone = new ArrayList<>(HeaderSectionParser.names(doc.version()));
        gone.removeAll(HeaderSectionParser.names(target));
        if (!gone.isEmpty()) {
            lost.add("header variables not in " + target + ": " + gone);
        }
        if (!filledHeader.isEmpty()) {
            lost.add("header variables written with the value most samples of " + target + " have: " + filledHeader);
        }
        if (!zeroHeader.isEmpty()) {
            lost.add("header variables written as 0 or null: " + zeroHeader);
        }
        if (!target.from(DwgVersion.R2004) && doc.header() != null) {
            // before R2004 a CMC is a color index (§2.11): true colors and book colors of the
            // R2004+ header (CECOLOR, DIMCLRD ...) are written as their index
            List<String> colors = new ArrayList<>();
            for (Map.Entry<String, Object> e : doc.header().toMap().entrySet()) {
                if (e.getValue() instanceof io.dwg.core.type.CmColor) {
                    int method = ((io.dwg.core.type.CmColor) e.getValue()).getColorType() & 0xFF;
                    if (method != 0 && method != 0xC0 && method != 0xC1 && method != 0xC3) {
                        colors.add(e.getKey());
                    }
                }
            }
            if (!colors.isEmpty()) {
                java.util.Collections.sort(colors);
                lost.add("header variable colors written as their color index: " + colors);
            }
        }
    }

    private final List<String> filledHeader = new ArrayList<>();
    private final List<String> zeroHeader = new ArrayList<>();

    /** The named object dictionary entries the DICTIONARY_* variables point to (all samples). */
    private static final String[][] DICTIONARIES = {
        {"DICTIONARY_LAYOUTS", "ACAD_LAYOUT"}, {"DICTIONARY_PLOTSETTINGS", "ACAD_PLOTSETTINGS"},
        {"DICTIONARY_PLOTSTYLES", "ACAD_PLOTSTYLENAME"}, {"DICTIONARY_COLORS", "ACAD_COLOR"},
        {"DICTIONARY_MATERIALS", "ACAD_MATERIAL"}, {"DICTIONARY_VISUALSTYLE", "ACAD_VISUALSTYLE"},
        {"DICTIONARY_ACAD_GROUP", "ACAD_GROUP"}, {"DICTIONARY_ACAD_MLINESTYLE", "ACAD_MLINESTYLE"},
    };

    /**
     * The header variables of a drawing of another version, for {@link #target}: a variable the
     * drawing's version has not gets
     * <ul>
     *   <li>its counterpart: DIMATFIT and DIMFIT, DIMLUNIT and DIMUNIT (R14 and R2000 copies of
     *       the same drawings agree);</li>
     *   <li>DIMBLK, DIMBLK1, DIMBLK2: block names up to R14, block handles from R2000, turned into
     *       each other with the drawing's block records;</li>
     *   <li>the DICTIONARY_* handles: the entries of the named object dictionary (all samples of
     *       all versions have them so);</li>
     *   <li>FINGERPRINTGUID, VERSIONGUID: GUIDs made from the drawing's creation and update times;</li>
     *   <li>otherwise the value of {@link io.dwg.sections.header.VersionDefaults}, or 0 / null.</li>
     * </ul>
     */
    private HeaderVariables forTarget(DwgDocument doc, HeaderVariables header, ObjectWriteContext c) {
        filledHeader.clear();
        zeroHeader.clear();
        created.clear();
        replaced.clear();
        if (doc.version() == null || doc.version() == target) {
            return header;
        }
        HeaderVariables h = new HeaderVariables();
        for (Map.Entry<String, Object> e : header.toMap().entrySet()) {
            h.set(e.getKey(), e.getValue());
        }
        List<String> source = HeaderSectionParser.names(doc.version());
        String[][] counterparts = {{"DIMATFIT", "DIMFIT"}, {"DIMFIT", "DIMATFIT"}, {"DIMLUNIT", "DIMUNIT"}, {"DIMUNIT", "DIMLUNIT"}};
        for (String[] p : counterparts) {
            if (h.get(p[0]) == null && h.get(p[1]) != null) {
                h.set(p[0], h.get(p[1]));
            }
        }
        for (String name : new String[] {"DIMBLK", "DIMBLK1", "DIMBLK2"}) {
            Object v = h.get(name);
            if (!target.from(DwgVersion.R2000) && v instanceof DwgHandleRef) {
                h.set(name, c.blockName(((DwgHandleRef) v).rawHandle()));
            } else if (target.from(DwgVersion.R2000) && v instanceof String) {
                h.set(name, DwgHandleRef.of(c.blockHandle((String) v)));
            }
        }
        Object nodRef = h.get("DICTIONARY_NAMED_OBJECTS");
        DwgObject nod = nodRef instanceof DwgHandleRef ? doc.objectMap().get(((DwgHandleRef) nodRef).rawHandle()) : null;
        if (nod instanceof io.dwg.entities.concrete.DwgDictionary) {
            Map<String, DwgHandleRef> entries = ((io.dwg.entities.concrete.DwgDictionary) nod).entries();
            for (String[] d : DICTIONARIES) {
                DwgHandleRef entry = entries.get(d[1]);
                if (h.get(d[0]) == null && entry != null && !c.isLeftOut(entry.rawHandle())) {
                    h.set(d[0], entry);
                }
            }
        }
        for (String guid : new String[] {"FINGERPRINTGUID", "VERSIONGUID"}) {
            if (h.get(guid) == null) {
                String seed = guid + integer(h, "TDCREATE_DAY") + ":" + integer(h, "TDCREATE_MS") + ":"
                        + integer(h, "TDUPDATE_DAY") + ":" + integer(h, "TDUPDATE_MS");
                h.set(guid, "{" + java.util.UUID.nameUUIDFromBytes(seed.getBytes(java.nio.charset.StandardCharsets.UTF_8))
                        .toString().toUpperCase(java.util.Locale.ROOT) + "}");
            }
        }
        createViewportEntityHeaderControl(doc, h);
        createCellStyleMaps(doc, h, c);
        for (String name : HeaderSectionParser.names(target)) {
            if (source.contains(name) || header.get(name) != null && !name.startsWith("DIMBLK")) {
                continue;
            }
            if (h.get(name) == null && io.dwg.sections.header.VersionDefaults.header(name) != null) {
                h.set(name, io.dwg.sections.header.VersionDefaults.header(name));
                filledHeader.add(name);
            } else if (h.get(name) == null) {
                zeroHeader.add(name);
            }
        }
        return h;
    }

    /** Objects the file written has that the drawing does not ({@link #createViewportEntityHeaderControl}). */
    private final List<DwgObject> created = new ArrayList<>();

    /** The objects the file written has that the drawing does not: type and handle, one per object. */
    public List<String> created() {
        List<String> out = new ArrayList<>();
        for (DwgObject o : created) {
            out.add(o.objectType().name() + " " + Long.toHexString(o.handle()));
        }
        return out;
    }

    /**
     * R13-R2000 have the table of viewport entity headers (its control object in the header,
     * §9 and §20.4.69), R2004+ not. AutoCAD's R2000 copies of all 17 R2004 drawings have an empty
     * VP_ENT_HDR_CONTROL without owner; its handle is one AutoCAD keeps outside the R2004 file
     * (not a gap of it), so here it takes the next handle (HANDSEED), which moves on by one.
     */
    private void createViewportEntityHeaderControl(DwgDocument doc, HeaderVariables h) {
        if (target.from(DwgVersion.R2004)) {
            return;
        }
        for (DwgObject o : doc.objectMap().values()) {
            if (o.objectType() == io.dwg.entities.DwgObjectType.VP_ENT_HDR_CONTROL) {
                return;
            }
        }
        Object seed = h.get("HANDSEED");
        long handle = seed instanceof DwgHandleRef ? ((DwgHandleRef) seed).rawHandle() : 0;
        if (handle == 0 || doc.objectMap().containsKey(handle)) {
            return;
        }
        io.dwg.entities.concrete.DwgTableControl control =
                new io.dwg.entities.concrete.DwgTableControl(io.dwg.entities.DwgObjectType.VP_ENT_HDR_CONTROL);
        control.setHandle(handle);
        control.setRawTypeCode(io.dwg.entities.DwgObjectType.VP_ENT_HDR_CONTROL.typeCode());
        control.setOwnerHandle(DwgHandleRef.NULL);
        control.setXDicHandle(DwgHandleRef.NULL);
        created.add(control);
        h.set("VIEWPORT_ENTITY_HEADER_CONTROL_OBJECT", DwgHandleRef.of(handle));
        h.set("HANDSEED", DwgHandleRef.of(handle + 1));
    }

    /** Objects written in place of the drawing's ones of the same handle ({@link #createCellStyleMaps}). */
    private final Map<Long, DwgObject> replaced = new HashMap<>();

    /**
     * An R2010+ table style keeps its cell styles itself; AutoCAD's older copies keep its cell
     * styles _TITLE, _HEADER and _DATA in a CELLSTYLEMAP (§20.4.102) under the entry
     * ACAD_ROUNDTRIP_2008_TABLESTYLE_CELLSTYLEMAP of the style's extension dictionary (all 17
     * R2007 copies of the R2010 drawings; the R2010 styles have the dictionary, empty). Written
     * before R2010, such a map is made: the three cell styles as the style has them (decision 30:
     * AutoCAD's maps hold them field for field), owned by the dictionary, which is also its reactor,
     * at the next handle (HANDSEED). A style without an extension dictionary (R2018 samples) gets
     * one, as AutoCAD's copies have it: a hard owner dictionary of cloning 1 owned by the style,
     * which is its reactor, with the map as its only entry.
     */
    private void createCellStyleMaps(DwgDocument doc, HeaderVariables h, ObjectWriteContext c) {
        if (target.from(DwgVersion.R2010) || !doc.version().from(DwgVersion.R2010)) {
            return;
        }
        io.dwg.sections.classes.DwgClassDefinition mapClass =
                doc.classRegistry().findByDxfName("CELLSTYLEMAP").orElse(null);
        if (mapClass == null) {
            return;
        }
        List<DwgObject> styles = new ArrayList<>();
        for (DwgObject o : doc.objectMap().values()) {
            if (o.objectType() == io.dwg.entities.DwgObjectType.ACAD_TABLESTYLE) {
                styles.add(o);
            }
        }
        styles.sort(Comparator.comparingLong(DwgObject::handle));
        for (DwgObject style : styles) {
            Object cellStyles = ((io.dwg.entities.ValueHolder) style).value("CELLSTYLES");
            DwgHandleRef xdic = style.xDicHandle().orElse(null);
            DwgObject d = xdic == null ? null : doc.objectMap().get(xdic.rawHandle());
            Object seed = h.get("HANDSEED");
            long handle = seed instanceof DwgHandleRef ? ((DwgHandleRef) seed).rawHandle() : 0;
            boolean made = xdic == null || xdic.isNull();
            if (!(cellStyles instanceof List) || handle == 0 || reasons.containsKey(style.handle())
                    || !made && (!(d instanceof io.dwg.entities.concrete.DwgDictionary) || reasons.containsKey(d.handle())
                    || ((io.dwg.entities.concrete.DwgDictionary) d).getEntry(io.dwg.sections.objects.readers.TableStyles.CELL_STYLE_MAP) != null)) {
                continue;
            }
            if (made) {
                io.dwg.entities.concrete.DwgDictionary dictionary = new io.dwg.entities.concrete.DwgDictionary();
                dictionary.setHandle(handle);
                dictionary.setRawTypeCode(io.dwg.entities.DwgObjectType.DICTIONARY.typeCode());
                dictionary.setOwnerHandle(DwgHandleRef.of(style.handle()));
                dictionary.addReactorHandle(DwgHandleRef.of(style.handle()));
                dictionary.setDuplicateRecordCloning(1);
                dictionary.setHardOwner(true);
                created.add(dictionary);
                c.setExtensionDictionary(style.handle(), handle);
                d = dictionary;
                handle++;
            }
            List<Object> kept = new ArrayList<>();
            for (Object s : (List<?>) cellStyles) {
                Object name = s instanceof Map ? ((Map<?, ?>) s).get("NAME") : null;
                if ("_TITLE".equals(name) || "_HEADER".equals(name) || "_DATA".equals(name)) {
                    kept.add(s);
                }
            }
            io.dwg.entities.concrete.DwgCellStyle map = new io.dwg.entities.concrete.DwgCellStyle();
            map.setHandle(handle);
            map.setRawTypeCode(mapClass.classNumber());
            map.setOwnerHandle(DwgHandleRef.of(d.handle()));
            map.addReactorHandle(DwgHandleRef.of(d.handle()));
            map.setValue("CELLSTYLES", kept);
            created.add(map);
            if (made) {
                ((io.dwg.entities.concrete.DwgDictionary) d).addName(io.dwg.sections.objects.readers.TableStyles.CELL_STYLE_MAP);
                ((io.dwg.entities.concrete.DwgDictionary) d).addEntry(io.dwg.sections.objects.readers.TableStyles.CELL_STYLE_MAP,
                        DwgHandleRef.of(handle));
            } else {
                replaced.put(d.handle(), withEntry((io.dwg.entities.concrete.DwgDictionary) d,
                        io.dwg.sections.objects.readers.TableStyles.CELL_STYLE_MAP, handle));
            }
            h.set("HANDSEED", DwgHandleRef.of(handle + 1));
        }
    }

    /** A copy of {@code d} with the entry {@code name} for {@code handle} after its others. */
    private static io.dwg.entities.concrete.DwgDictionary withEntry(io.dwg.entities.concrete.DwgDictionary d,
            String name, long handle) {
        io.dwg.entities.concrete.DwgDictionary copy = new io.dwg.entities.concrete.DwgDictionary();
        copy.setHandle(d.handle());
        copy.setRawTypeCode(d.rawTypeCode());
        copy.setOwnerHandle(d.ownerHandle());
        d.xDicHandle().ifPresent(copy::setXDicHandle);
        for (DwgHandleRef r : d.reactorHandles()) {
            copy.addReactorHandle(r);
        }
        for (io.dwg.entities.XDataRecord x : d.xData()) {
            copy.addXData(x);
        }
        copy.setDuplicateRecordCloning(d.duplicateRecordCloning());
        copy.setHardOwner(d.isHardOwner());
        for (String n : d.names()) {
            copy.addName(n);
            copy.addEntry(n, d.entries().get(n));
        }
        copy.addName(name);
        copy.addEntry(name, DwgHandleRef.of(handle));
        return copy;
    }

    /** {@link #nulledReferences} and {@link #lost} from what writing the objects noted. */
    private void report(DwgDocument doc, ObjectWriteContext context) {
        for (Map.Entry<Long, List<Long>> e : context.nulledReferences().entrySet()) {
            DwgObject o = doc.objectMap().get(e.getKey());
            StringBuilder s = new StringBuilder(o.objectType() + " " + Long.toHexString(e.getKey()) + " referred to");
            for (long h : e.getValue()) {
                s.append(' ').append(Long.toHexString(h));
            }
            nulled.add(s.toString());
        }
        for (Map.Entry<String, Integer> e : context.lost().entrySet()) {
            lost.add(e.getKey() + ": " + e.getValue() + " objects");
        }
    }

    /**
     * The context for writing the objects of {@code doc}, and the objects that are not written
     * (decision (a) of the design: left out and reported): those that cannot be written into an
     * R2000 file, and with them everything they own (their extension dictionaries and what is in
     * them, the records of a table they own ...). References to them are left out where the
     * writer knows them (see {@link ObjectWriteContext#setLeftOut}).
     */
    private ObjectWriteContext prepare(DwgDocument doc, Charset charset) {
        Map<String, Long> applications = new HashMap<>();
        for (DwgAppId app : doc.objects(DwgAppId.class)) {
            applications.put(app.name(), app.handle());
        }
        ObjectWriteContext context = new ObjectWriteContext(applications, doc.codePage(), charset);
        context.setSourceVersion(doc.version());
        context.setSourceMaintenance(doc.maintenanceVersion());
        encoder = new ObjectEncoder(doc.classRegistry());
        targetClasses = io.dwg.sections.objects.TypeCodes.classesFor(doc.customClasses(), doc.version(), target);
        targetRegistry = io.dwg.sections.objects.TypeCodes.registry(targetClasses);
        encoder.setTargetClasses(targetRegistry);
        reasons.clear();
        leftOut.clear();
        nulled.clear();
        lost.clear();
        proxies.clear();
        context.setLinetypes(linetype(doc, true), linetype(doc, false));
        Map<Long, String> blockNames = new HashMap<>();
        Map<String, Long> blockHandles = new HashMap<>();
        for (io.dwg.entities.concrete.DwgBlockHeader block : doc.objects(io.dwg.entities.concrete.DwgBlockHeader.class)) {
            if (block.name() != null) {
                blockNames.put(block.handle(), block.name());
                blockHandles.put(block.name().toUpperCase(java.util.Locale.ROOT), block.handle());
            }
        }
        context.setBlocks(blockNames, blockHandles);
        context.setLinks(io.dwg.sections.objects.EntityChains.toLinks(doc.objectMap().values()));
        context.setObjects(doc.objectMap());
        if (target.from(DwgVersion.R2010) && !doc.version().from(DwgVersion.R2010)) {
            leaveOutCellStyleMaps(doc);
        }
        if (target.from(DwgVersion.R2004)) {
            // R2004+ have no table of viewport entity headers (§9: its control object is an R13-R2000
            // variable); AutoCAD's R2004 copies of all 17 R2000 drawings have none (its records go with it)
            for (DwgObject o : doc.objectMap().values()) {
                if (o.objectType() == io.dwg.entities.DwgObjectType.VP_ENT_HDR_CONTROL) {
                    reasons.put(o.handle(), "R2004+ have no viewport entity header table");
                }
            }
        }
        for (DwgObject o : doc.objectMap().values()) {
            if (reasons.containsKey(o.handle())) {
                continue;
            }
            if (!wrapAsProxies && ObjectEncoder.wrapsAsProxy(o, doc.version(), target)) {
                reasons.put(o.handle(), "kept as the bytes of " + doc.version() + ", which " + target
                        + " has no frame for (no proxies: wrapAsProxies)");
                continue;
            }
            if (!encoder.writes(o, target, context)) {
                reasons.put(o.handle(), ((AbstractDwgObject) o).rawData() != null
                        ? "kept as the bytes of " + doc.version() + ", not those of " + target : "not written yet");
                continue;
            }
            try {
                encoder.encode(o, target, doc.encodings().get(o.handle()), context);
            } catch (Exception e) {
                reasons.put(o.handle(), e.toString());
                continue;
            }
            if (ObjectEncoder.wrapsAsProxy(o, doc.version(), target)) {
                String type = io.dwg.entities.concrete.DwgGenericEntity.classNameOf(o) != null
                ? io.dwg.entities.concrete.DwgGenericEntity.classNameOf(o) : o.objectType().name();
                proxies.add(type + " " + Long.toHexString(o.handle()));
            }
        }
        // what a left-out object owns goes with it
        boolean more = true;
        while (more) {
            more = false;
            for (DwgObject o : doc.objectMap().values()) {
                DwgHandleRef owner = o.ownerHandle();
                if (!reasons.containsKey(o.handle()) && owner != null && reasons.containsKey(owner.rawHandle())) {
                    reasons.put(o.handle(), "owned by " + Long.toHexString(owner.rawHandle()) + ", which is left out");
                    more = true;
                }
            }
        }
        context.setLeftOut(reasons.keySet());
        context.setLinks(io.dwg.sections.objects.EntityChains.toLinks(doc.objectMap().values(), reasons.keySet()));
        for (Map.Entry<Long, String> e : reasons.entrySet()) {
            DwgObject o = doc.objectMap().get(e.getKey());
            String type = io.dwg.entities.concrete.DwgGenericEntity.classNameOf(o) != null
                ? io.dwg.entities.concrete.DwgGenericEntity.classNameOf(o) : o.objectType().name();
            leftOut.add(type + " " + Long.toHexString(e.getKey()) + ": " + e.getValue());
        }
        return context;
    }

    /**
     * The cell style maps of the table styles of an older drawing (spec §20.4.102, under the
     * extension dictionary entry ACAD_ROUNDTRIP_2008_TABLESTYLE_CELLSTYLEMAP): an R2010+ table
     * style holds the cell styles itself, and AutoCAD's R2010+ copies of the samples have no map
     * (all pairs). The dictionary stays, without the entry, as in most of them (34 of 36 R2010
     * and R2013 copies).
     */
    private void leaveOutCellStyleMaps(DwgDocument doc) {
        for (io.dwg.entities.concrete.DwgTableStyle style : doc.objects(io.dwg.entities.concrete.DwgTableStyle.class)) {
            io.dwg.entities.concrete.DwgCellStyle map = io.dwg.sections.objects.readers.TableStyles.mapObject(style,
                    h -> doc.objectMap().get(h));
            if (map == null) {
                continue;
            }
            String why = "the cell styles of table style " + Long.toHexString(style.handle())
                    + ", which an R2010+ table style holds itself";
            reasons.put(map.handle(), why);
        }
    }

    /** The header variables, with handles of objects that are not written made null. */
    private static HeaderVariables withoutLeftOut(HeaderVariables header, ObjectWriteContext c) {
        HeaderVariables copy = null;
        for (Map.Entry<String, Object> e : header.toMap().entrySet()) {
            if (e.getValue() instanceof DwgHandleRef && c.isLeftOut(((DwgHandleRef) e.getValue()).rawHandle())) {
                if (copy == null) {
                    copy = new HeaderVariables();
                    for (Map.Entry<String, Object> x : header.toMap().entrySet()) {
                        copy.set(x.getKey(), x.getValue());
                    }
                }
                copy.set(e.getKey(), DwgHandleRef.of(0));
            }
        }
        return copy == null ? header : copy;
    }

    /**
     * The BYBLOCK linetype (the second of the linetype table's records after its entries) or, for
     * {@code byBlock} false, the linetype named CONTINUOUS; 0 when there is none.
     */
    private static long linetype(DwgDocument doc, boolean byBlock) {
        if (byBlock) {
            for (DwgObject o : doc.objectMap().values()) {
                if (o instanceof io.dwg.entities.concrete.DwgTableControl
                        && o.objectType() == io.dwg.entities.DwgObjectType.LTYPE_CONTROL) {
                    List<DwgHandleRef> d = ((io.dwg.entities.concrete.DwgTableControl) o).defaults();
                    return d.size() >= 2 ? d.get(1).rawHandle() : 0;
                }
            }
            return 0;
        }
        for (io.dwg.entities.concrete.DwgLtype lt : doc.objects(io.dwg.entities.concrete.DwgLtype.class)) {
            if ("CONTINUOUS".equalsIgnoreCase(lt.name())) {
                return lt.handle();
            }
        }
        return 0;
    }

    private ObjectEncoder encoder;

    /** The classes of the file written ({@link io.dwg.sections.objects.TypeCodes#classesFor}) and their registry. */
    private List<io.dwg.sections.classes.DwgClassDefinition> targetClasses;
    private io.dwg.sections.classes.DwgClassRegistry targetRegistry;
    private R2000FileLayout layoutUsed;
    /** The bytes between the objects of the file's objects section (R2004+), by the object after them; the tail under Long.MIN_VALUE. */
    private Map<Long, byte[]> containerGaps;

    /**
     * The bytes an R2004+ objects section has between its objects (files saved part by part have
     * them), by the handle of the object after them, and after the last object (key
     * Long.MIN_VALUE): the objects in the order of their addresses, from the end of the RL 0x0DCA.
     */
    private Map<Long, byte[]> gaps(DwgDocument doc, byte[] section) {
        if (section == null) {
            return null;
        }
        List<HandleEntry> entries = new ArrayList<>(doc.handleRegistry().sortedEntries());
        entries.sort(Comparator.comparingLong(HandleEntry::offset));
        Map<Long, byte[]> out = new HashMap<>();
        long end = 4;
        for (HandleEntry e : entries) {
            long[] x = io.dwg.format.r2000.R2000Objects.extent(section, e.offset(), target.from(DwgVersion.R2010));
            if (x == null || x[0] < end) {
                continue;
            }
            if (x[0] > end) {
                out.put(e.handle(), java.util.Arrays.copyOfRange(section, (int) end, (int) x[0]));
            }
            end = x[1];
        }
        if (end < section.length) {
            out.put(Long.MIN_VALUE, java.util.Arrays.copyOfRange(section, (int) end, section.length));
        }
        return out;
    }
    private final Map<Long, String> reasons = new java.util.TreeMap<>();

    private byte[] objects(DwgDocument doc, ObjectWriteContext context, long at, List<HandleEntry> map) {
        context.lost().clear();                    // counted again while writing (not in the trial of prepare)
        Map<Long, Long> oldAddress = new HashMap<>();
        for (HandleEntry e : doc.handleRegistry().sortedEntries()) {
            oldAddress.put(e.handle(), e.offset());
        }
        List<DwgObject> order = new ArrayList<>();
        for (DwgObject o : doc.objectMap().values()) {
            order.add(replaced.getOrDefault(o.handle(), o));
        }
        order.addAll(created);
        order.sort(Comparator.comparingLong((DwgObject o) -> oldAddress.getOrDefault(o.handle(), Long.MAX_VALUE))
                .thenComparingLong(DwgObject::handle));
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        for (DwgObject o : order) {
            if (reasons.containsKey(o.handle())) {
                continue;
            }
            EncodingRecord record = doc.encodings().get(o.handle());
            byte[] b;
            try {
                b = encoder.encode(o, target, record, context);
            } catch (Exception e) {
                throw new IllegalStateException("object " + Long.toHexString(o.handle()) + " failed the second time", e);
            }
            byte[] gap = layoutUsed != null && doc.fileLayout() == layoutUsed ? layoutUsed.gapBefore(o.handle())
                    : containerGaps != null ? containerGaps.get(o.handle()) : null;
            if (gap != null) {
                out.write(gap, 0, gap.length);         // bytes the file had between objects
            }
            map.add(new HandleEntry(o.handle(), at + out.size()));
            out.write(b, 0, b.length);
        }
        return out.toByteArray();
    }

    private static int integer(HeaderVariables header, String name) {
        Object v = header.get(name);
        return v instanceof Number ? ((Number) v).intValue() : 0;
    }
}
