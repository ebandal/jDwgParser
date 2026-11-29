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
 * Writes a document as an R13, R14, R2000 or R2004 file (doc/records/design-version-neutral-model.md,
 * stages 2–4; R2004: see {@link #writeR2004}). Not part of the API yet.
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

    /**
     * What the written version cannot hold: per kind of value, how many objects had it (R2000
     * lineweights and plot styles in R13/R14 ...), and the header variables of the drawing's
     * version that the written one does not have, or that it has and the drawing does not (those
     * are written with a default value).
     */
    public List<String> lost() { return lost; }

    /** The version written: R13, R14, R2000 or R2004. */
    private final DwgVersion target;

    /** A writer of R2000 files. */
    public DwgFileWriter() {
        this(DwgVersion.R2000);
    }

    /**
     * A writer of {@code target} files: R13, R14 or R2000 (they share the file structure, spec
     * §3), or R2004 (the container of spec chapter 4).
     */
    public DwgFileWriter(DwgVersion target) {
        if (target.from(DwgVersion.R2007) || !target.from(DwgVersion.R13)) {
            throw new IllegalArgumentException(target + " is not R13, R14, R2000 or R2004");
        }
        this.target = target;
    }

    public byte[] write(DwgDocument doc) throws Exception {
        if (target == DwgVersion.R2004) {
            return writeR2004(doc);
        }
        R2000FileLayout layout = doc.fileLayout() != null && doc.version() == target ? doc.fileLayout() : null;
        if (layout == null) {
            layout = R2000FileLayout.standard(target);
        }
        Charset charset = DwgStringDecoder.charsetForDwgCodePage(doc.codePage());
        layoutUsed = layout;
        ObjectWriteContext context = prepare(doc, charset);
        HeaderVariables header = withoutLeftOut(doc.header(), context);
        // the maintenance version of the file read, if it was an R2000 file
        int maintenance = doc.version() == target ? doc.maintenanceVersion() : layout.standardMaintenance();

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
                    b = ClassesSectionParser.write(doc.customClasses(), target,
                            doc.sectionEncodings().get("AcDb:Classes"), charset);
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
        if (doc.version() != target && doc.version() != null && !doc.version().from(DwgVersion.R2004)) {
            List<String> before = HeaderSectionParser.names(doc.version());
            List<String> after = HeaderSectionParser.names(target);
            List<String> gone = new ArrayList<>(before);
            gone.removeAll(after);
            List<String> added = new ArrayList<>(after);
            added.removeAll(before);
            if (!gone.isEmpty()) {
                lost.add("header variables not in " + target + ": " + gone);
            }
            if (!added.isEmpty()) {
                lost.add("header variables written with a default: " + added);
            }
        }
        byte[] file = out.toByteArray();
        byte[] fileHeader = R2000FileParts.fileHeader(target, layout, imageSeeker, maintenance, doc.codePage(), sections);
        System.arraycopy(fileHeader, 0, file, 0, headerSize);
        return file;
    }

    /**
     * An R2004 file (spec chapter 4): the header variables, classes, objects, handles, AuxHeader,
     * template and object free space from the model, the other sections (preview, summary
     * information, application information, file dependencies, revision history ...) as the
     * file had them. Only for a document read from an R2004 file with
     * {@link DwgReader#keepEncodings} for now: one without the file's container is to do.
     */
    private byte[] writeR2004(DwgDocument doc) throws Exception {
        io.dwg.format.r2004.R2004FileLayout container = doc.version() == target ? doc.containerLayout() : null;
        if (container == null) {
            throw new UnsupportedOperationException("an R2004 file without the container of an R2004 file is not written yet");
        }
        Charset charset = DwgStringDecoder.charsetForDwgCodePage(doc.codePage());
        layoutUsed = null;
        ObjectWriteContext context = prepare(doc, charset);
        HeaderVariables header = withoutLeftOut(doc.header(), context);
        Map<String, byte[]> sections = new HashMap<>();
        sections.put("AcDb:Header", HeaderSectionParser.write(header, target, doc.sectionEncodings().get("AcDb:Header"), charset));
        sections.put("AcDb:Classes", ClassesSectionParser.write(doc.customClasses(), target,
                doc.sectionEncodings().get("AcDb:Classes"), charset));

        // the objects section starts with the RL 0x0DCA (as R2000 files after the classes); the
        // object map gives offsets within the section
        List<HandleEntry> map = new ArrayList<>();
        byte[] objects = objects(doc, context, 4, map);
        byte[] section = new byte[4 + objects.length];
        section[0] = (byte) 0xCA;
        section[1] = 0x0D;
        System.arraycopy(objects, 0, section, 4, objects.length);
        sections.put("AcDb:AcDbObjects", section);
        map.sort(Comparator.comparingLong(HandleEntry::handle));
        byte[] oldHandles = container.sectionData("AcDb:Handles");
        sections.put("AcDb:Handles", HandlesSectionParser.write(map,
                oldHandles == null ? null : HandlesSectionParser.sectionCounts(oldHandles)));

        byte[] auxBytes = container.sectionData("AcDb:AuxHeader");
        AuxHeader aux = auxBytes == null || auxBytes.length != AuxHeader.SIZE ? null : AuxHeader.read(auxBytes);
        if (aux != null) {
            Object seed = header.get("HANDSEED");
            sections.put("AcDb:AuxHeader", aux.write((int) aux.get("VERSION"), doc.maintenanceVersion(), doc.saveCount(),
                    integer(header, "TDCREATE_DAY"), integer(header, "TDCREATE_MS"),
                    integer(header, "TDUPDATE_DAY"), integer(header, "TDUPDATE_MS"),
                    seed instanceof DwgHandleRef ? ((DwgHandleRef) seed).rawHandle() : 0));
        }
        Object d = header.get("TEMPLATEDESCRIPTION");
        sections.put("AcDb:Template", R2000FileParts.template(d == null ? new byte[0] : d.toString().getBytes(charset),
                integer(header, "MEASUREMENT")));
        byte[] free = container.sectionData("AcDb:ObjFreeSpace");
        if (free != null && free.length >= 16) {
            // §21: the update time at 8 and 12; the other fields as they were (R2004 files have
            // 0xFFFF0000 where R2000 files have the object count, and 0 for the objects' address)
            free = free.clone();
            java.nio.ByteBuffer bb = java.nio.ByteBuffer.wrap(free).order(java.nio.ByteOrder.LITTLE_ENDIAN);
            bb.putInt(8, integer(header, "TDUPDATE_DAY"));
            bb.putInt(12, integer(header, "TDUPDATE_MS"));
            sections.put("AcDb:ObjFreeSpace", free);
        }
        report(doc, context);
        return container.write(sections);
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
        encoder = new ObjectEncoder(doc.classRegistry());
        reasons.clear();
        leftOut.clear();
        nulled.clear();
        lost.clear();
        context.setLinetypes(linetype(doc, true), linetype(doc, false));
        context.setLinks(io.dwg.sections.objects.EntityChains.toLinks(doc.objectMap().values()));
        for (DwgObject o : doc.objectMap().values()) {
            if (!encoder.writes(o, target, context)) {
                reasons.put(o.handle(), ((AbstractDwgObject) o).rawData() != null
                        ? "kept as the bytes of " + doc.version() + ", not those of " + target : "not written yet");
                continue;
            }
            try {
                encoder.encode(o, target, doc.encodings().get(o.handle()), context);
            } catch (Exception e) {
                reasons.put(o.handle(), e.toString());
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
            String type = o instanceof io.dwg.entities.concrete.DwgGenericObject && ((io.dwg.entities.concrete.DwgGenericObject) o).className() != null
                    ? ((io.dwg.entities.concrete.DwgGenericObject) o).className() : o.objectType().name();
            leftOut.add(type + " " + Long.toHexString(e.getKey()) + ": " + e.getValue());
        }
        return context;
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
    private R2000FileLayout layoutUsed;
    private final Map<Long, String> reasons = new java.util.TreeMap<>();

    private byte[] objects(DwgDocument doc, ObjectWriteContext context, long at, List<HandleEntry> map) {
        context.lost().clear();                    // counted again while writing (not in the trial of prepare)
        Map<Long, Long> oldAddress = new HashMap<>();
        for (HandleEntry e : doc.handleRegistry().sortedEntries()) {
            oldAddress.put(e.handle(), e.offset());
        }
        List<DwgObject> order = new ArrayList<>(doc.objectMap().values());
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
            byte[] gap = layoutUsed != null && doc.fileLayout() == layoutUsed ? layoutUsed.gapBefore(o.handle()) : null;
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
